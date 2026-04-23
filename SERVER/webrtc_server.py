import asyncio
import concurrent.futures
import datetime
import json
import os
import queue
import re
import ssl
import threading
import time
import urllib.error
import urllib.request
import zipfile

import av
import cv2
import numpy as np
from aiohttp import web
from aiortc import RTCPeerConnection, RTCSessionDescription
from aiortc.mediastreams import MediaStreamError
from cryptography import x509
from cryptography.hazmat.backends import default_backend
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID
from ultralytics import YOLO

pcs = set()
BASE_DIR = os.path.dirname(os.path.abspath(__file__))

CERT_FILE = os.path.join(BASE_DIR, "cert.pem")
KEY_FILE = os.path.join(BASE_DIR, "key.pem")
MODEL_FILE = os.path.join(BASE_DIR, "yolo26n-face.pt")
CASCADE_FILE = os.path.join(cv2.data.haarcascades, "haarcascade_frontalface_default.xml")
EMOTION_MODEL_FILE = os.path.join(BASE_DIR, "facial_expression_recognition_mobilefacenet_2022july.onnx")
EMOTION_LABELS_7 = ["angry", "disgust", "fear", "happy", "neutral", "sad", "surprise"]
EMOTION_LABELS_8 = ["neutral", "happy", "surprise", "sad", "angry", "disgust", "fear", "contempt"]
DETECTION_FPS = 15.0
DETECTION_HOLD_SECS = 0.3   # hold last bbox for this long when model returns no detections
CONTROL_EMIT_FPS = 15.0     # send control payload rate to Android app
DISPLAY_FPS = 30.0           # max display rate — skip frames above this to reduce overhead
WINDOW_W, WINDOW_H = 960, 540
VOSK_MODEL_DIR = os.path.join(BASE_DIR, "models", "vosk-model-small-ru-0.22")
VOSK_MODEL_ZIP = os.path.join(BASE_DIR, "models", "vosk-model-small-ru-0.22.zip")
LLM_API_URL = "http://127.0.0.1:8080/v1/chat/completions"
LLM_MODEL = "qwen2.5-1.5b-instruct"
LLM_SYSTEM_PROMPT = (
    "Ты локальный голосовой ассистент на русском языке.\n"
    "Ты можешь выдать ТОЛЬКО одно из действий для ESP: none, blink_x1, blink_x2, blink_x3.\n"
    "Если пользователь просит моргнуть/мигнуть светодиодом 1, 2 или 3 раза, выбери соответствующее действие.\n"
    "Если пользователь явно просит управление ESP, но команда не поддерживается, выбери action=none и в reply напиши: Непонятная команда.\n"
    "Для обычных разговорных запросов action=none и ответь кратко по делу (1-2 предложения). Не используй фразу 'Непонятная команда' для обычного диалога.\n"
    "Верни СТРОГО JSON без markdown и без пояснений, формат:\n"
    "{\"reply\":\"<текст ответа>\",\"action\":\"none|blink_x1|blink_x2|blink_x3\"}"
)
LLM_CHAT_FALLBACK_PROMPT = (
    "Ты локальный голосовой ассистент. Отвечай по-русски, кратко и по делу, максимум 2-3 предложения."
)

try:
    from vosk import KaldiRecognizer, Model as VoskModel
    VOSK_AVAILABLE = True
except Exception:
    KaldiRecognizer = None
    VoskModel = None
    VOSK_AVAILABLE = False


class EmotionClassifier:
    """Классификатор эмоций по кропу лица (ONNX через OpenCV DNN)."""

    def __init__(self, model_path: str):
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Emotion model file not found: {model_path}")
        self._net = cv2.dnn.readNetFromONNX(model_path)
        self._lock = threading.Lock()
        self._usable = True
        self._error_logged = False
        self._input_size = self._resolve_input_size()
        print(f"[Emotion] ONNX loaded: {model_path} (input={self._input_size}x{self._input_size})")

    def _resolve_input_size(self) -> int:
        for size in (224, 112, 64, 48):
            try:
                blob = cv2.dnn.blobFromImage(
                    np.zeros((size, size, 3), dtype=np.uint8),
                    scalefactor=1.0 / 255.0,
                    size=(size, size),
                    mean=(0.0, 0.0, 0.0),
                    swapRB=True,
                    crop=False,
                )
                with self._lock:
                    self._net.setInput(blob)
                    output = self._net.forward()
                if output is not None and output.size > 0:
                    return size
            except Exception:
                continue
        raise RuntimeError("Could not infer compatible ONNX input size (tried 224/112/64/48)")

    @staticmethod
    def _softmax(x: np.ndarray) -> np.ndarray:
        x = x - np.max(x)
        ex = np.exp(x)
        den = np.sum(ex)
        if den <= 0:
            return np.zeros_like(x, dtype=np.float32)
        return ex / den

    def predict(self, face_bgr) -> tuple[str, float]:
        if not self._usable:
            return "unknown", 0.0
        if face_bgr is None or face_bgr.size == 0:
            return "unknown", 0.0

        try:
            face = cv2.resize(face_bgr, (self._input_size, self._input_size), interpolation=cv2.INTER_AREA)
            blob = cv2.dnn.blobFromImage(
                face,
                scalefactor=1.0 / 255.0,
                size=(self._input_size, self._input_size),
                mean=(0.0, 0.0, 0.0),
                swapRB=True,
                crop=False,
            )
            with self._lock:
                self._net.setInput(blob)
                output = self._net.forward()
        except Exception as exc:
            self._usable = False
            if not self._error_logged:
                self._error_logged = True
                print(f"[Emotion] ONNX inference disabled due to error: {exc}")
                print("[Emotion] Falling back to happy/unknown behavior.")
            return "unknown", 0.0

        logits = np.array(output).reshape(-1).astype(np.float32)
        if logits.size == 0:
            return "unknown", 0.0

        probs = self._softmax(logits)
        cls_id = int(np.argmax(probs))
        conf = float(probs[cls_id])
        if probs.size == 8:
            labels = EMOTION_LABELS_8
        else:
            labels = EMOTION_LABELS_7
        label = labels[cls_id] if cls_id < len(labels) else f"class_{cls_id}"
        return label, conf

    @property
    def usable(self) -> bool:
        return self._usable


class EmotionProcessor:
    """YOLO-инференс и отрисовка поверх входного кадра."""

    def __init__(
        self,
        model_path: str,
        emotion_classifier: EmotionClassifier | None = None,
        conf: float = 0.25,
        iou: float = 0.5,
    ):
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Model file not found: {model_path}")
        self._model = YOLO(model_path)
        self._names = getattr(self._model, "names", {})
        self._conf = conf
        self._iou = iou
        self._emotion_classifier = emotion_classifier
        self._lock = threading.Lock()

    @staticmethod
    def _stable_color(cls_id: int) -> tuple[int, int, int]:
        base = int(cls_id)
        r = (37 * (base + 1)) % 255
        g = (17 * (base + 7)) % 255
        b = (91 * (base + 13)) % 255
        return int(b), int(g), int(r)

    def process_frame(self, frame_bgr):
        with self._lock:
            results = self._model.predict(
                source=frame_bgr,
                conf=self._conf,
                iou=self._iou,
                verbose=False,
            )

        result = results[0]
        output = frame_bgr.copy()
        detections = []
        best_conf = 0.0

        if result.boxes is not None and len(result.boxes) > 0:
            boxes = result.boxes.xyxy.cpu().numpy()
            cls_ids = result.boxes.cls.int().cpu().tolist()
            confs = result.boxes.conf.float().cpu().tolist()

            for idx, box in enumerate(boxes):
                x1, y1, x2, y2 = map(int, box)
                cls_id = cls_ids[idx] if idx < len(cls_ids) else -1
                conf = float(confs[idx]) if idx < len(confs) else 0.0
                label = str(self._names.get(cls_id, cls_id))
                emotion = "happy"
                emotion_conf = conf
                if self._emotion_classifier is not None:
                    h, w = frame_bgr.shape[:2]
                    x1c, y1c = max(0, x1), max(0, y1)
                    x2c, y2c = min(w, x2), min(h, y2)
                    if x2c > x1c and y2c > y1c:
                        face_crop = frame_bgr[y1c:y2c, x1c:x2c]
                        emotion, emotion_conf = self._emotion_classifier.predict(face_crop)

                if emotion_conf >= best_conf:
                    best_conf = emotion_conf
                    label = emotion

                detections.append(
                    {
                        "label": label,
                        "confidence": round(float(emotion_conf), 4),
                        "bbox": [x1, y1, x2, y2],
                    }
                )

                color = self._stable_color(cls_id if cls_id >= 0 else 0)
                cv2.rectangle(output, (x1, y1), (x2, y2), color, 2)
                cv2.putText(
                    output,
                    f"{label} {emotion_conf:.2f}",
                    (x1, max(20, y1 - 8)),
                    cv2.FONT_HERSHEY_SIMPLEX,
                    0.5,
                    (255, 255, 255),
                    1,
                    cv2.LINE_AA,
                )

        command = detections[0]["label"] if detections else "unknown"
        if not detections:
            best_conf = 0.0

        payload = {
            "emotion": command,
            "confidence": round(best_conf, 4),
            "detections": detections,
        }
        return output, payload


class FacePresenceDetector:
    """Резервный детектор лица для случая, когда YOLO-веса несовместимы."""

    def __init__(self, cascade_path: str):
        if not os.path.exists(cascade_path):
            raise FileNotFoundError(f"Cascade file not found: {cascade_path}")
        self._cascade = cv2.CascadeClassifier(cascade_path)
        if self._cascade.empty():
            raise RuntimeError(f"Failed to load Haar cascade: {cascade_path}")

    def detect_and_annotate(self, frame_bgr, emotion_classifier: EmotionClassifier | None = None):
        output = frame_bgr.copy()
        gray = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2GRAY)
        faces = self._cascade.detectMultiScale(
            gray,
            scaleFactor=1.1,
            minNeighbors=5,
            minSize=(40, 40),
        )

        detections = []
        best_emotion = "unknown"
        best_conf = 0.0
        for (x, y, w, h) in faces:
            x1, y1, x2, y2 = int(x), int(y), int(x + w), int(y + h)
            face_crop = frame_bgr[y1:y2, x1:x2]
            if emotion_classifier is not None and emotion_classifier.usable:
                emotion, conf = emotion_classifier.predict(face_crop)
            else:
                emotion, conf = "happy", 1.0
            if conf >= best_conf:
                best_conf = conf
                best_emotion = emotion

            cv2.rectangle(output, (x1, y1), (x2, y2), (60, 220, 80), 2)
            cv2.putText(
                output,
                f"{emotion} {conf:.2f}",
                (x1, max(20, y1 - 8)),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.5,
                (255, 255, 255),
                1,
                cv2.LINE_AA,
            )
            detections.append({"label": emotion, "confidence": round(float(conf), 4), "bbox": [x1, y1, x2, y2]})

        payload = {
            "emotion": best_emotion if len(detections) > 0 else "unknown",
            "confidence": round(float(best_conf), 4) if len(detections) > 0 else 0.0,
            "detections": detections,
        }
        return output, payload


def draw_payload_overlay(frame_bgr, payload):
    """Draw detection boxes directly on frame_bgr (in-place, no copy)."""
    detections = payload.get("detections", []) if payload else []
    for det in detections:
        bbox = det.get("bbox", [])
        if len(bbox) != 4:
            continue
        x1, y1, x2, y2 = map(int, bbox)
        label = str(det.get("label", "unknown"))
        conf = float(det.get("confidence", 0.0))
        cv2.rectangle(frame_bgr, (x1, y1), (x2, y2), (60, 220, 80), 2)
        cv2.putText(
            frame_bgr,
            f"{label} {conf:.2f}",
            (x1, max(20, y1 - 8)),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.5,
            (255, 255, 255),
            1,
            cv2.LINE_AA,
        )


class VoskTranscriber:
    """Потоковый ASR (русский) на Vosk в отдельном потоке."""

    def __init__(self, model_dir: str, on_event):
        self._on_event = on_event
        self._audio_queue: queue.Queue[bytes | None] = queue.Queue(maxsize=200)
        self._stop = threading.Event()
        self._thread = None
        self.enabled = False
        self._last_partial = ""

        if not VOSK_AVAILABLE:
            print("[ASR] Vosk python package is not installed.")
            return
        if not os.path.isdir(model_dir):
            print(f"[ASR] Vosk model directory not found: {model_dir}")
            return

        try:
            self._model = VoskModel(model_dir)
            self._rec = KaldiRecognizer(self._model, 16000)
            self.enabled = True
            print(f"[ASR] Vosk model loaded: {model_dir}")
        except Exception as exc:
            print(f"[ASR] Failed to initialize Vosk: {exc}")
            self.enabled = False

    def start(self):
        if not self.enabled:
            self._on_event({"type": "asr_status", "status": "disabled"})
            return
        self._thread = threading.Thread(target=self._worker, name="VoskTranscriber", daemon=True)
        self._thread.start()
        self._on_event({"type": "asr_status", "status": "listening"})

    def stop(self):
        self._stop.set()
        try:
            self._audio_queue.put_nowait(None)
        except queue.Full:
            pass
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=1.0)
        self._on_event({"type": "asr_status", "status": "stopped"})

    def feed_pcm16(self, pcm_bytes: bytes):
        if not self.enabled or not pcm_bytes:
            return
        try:
            self._audio_queue.put_nowait(pcm_bytes)
        except queue.Full:
            # Drop oldest chunk to avoid drift/lag.
            try:
                _ = self._audio_queue.get_nowait()
                self._audio_queue.put_nowait(pcm_bytes)
            except Exception:
                pass

    def _worker(self):
        while not self._stop.is_set():
            try:
                chunk = self._audio_queue.get(timeout=0.2)
            except queue.Empty:
                continue
            if chunk is None:
                break
            try:
                if self._rec.AcceptWaveform(chunk):
                    data = json.loads(self._rec.Result())
                    text = (data.get("text") or "").strip()
                    if text:
                        self._on_event({"type": "asr_final", "text": text, "status": "final"})
                        self._last_partial = ""
                else:
                    data = json.loads(self._rec.PartialResult())
                    partial = (data.get("partial") or "").strip()
                    if partial and partial != self._last_partial:
                        self._last_partial = partial
                        self._on_event({"type": "asr_partial", "text": partial, "status": "partial"})
            except Exception as exc:
                self._on_event({"type": "asr_status", "status": f"error: {exc}"})


class LocalLlamaResponder:
    """Очередь запросов к локальному llama.cpp (OpenAI-compatible API)."""

    def __init__(self, api_url: str, model: str, on_event):
        self._api_url = api_url
        self._model = model
        self._on_event = on_event
        self._queue: queue.Queue[str | None] = queue.Queue(maxsize=50)
        self._stop = threading.Event()
        self._thread = None
        self._last_text = ""
        self._started = False
        self._allowed_actions = {"none", "blink_x1", "blink_x2", "blink_x3"}

    def start(self):
        if self._started:
            return
        self._started = True
        self._thread = threading.Thread(target=self._worker, name="LocalLlamaResponder", daemon=True)
        self._thread.start()
        self._on_event({"type": "llm_status", "status": "ready"})

    def stop(self):
        if not self._started:
            return
        self._started = False
        self._stop.set()
        try:
            self._queue.put_nowait(None)
        except queue.Full:
            pass
        if self._thread and self._thread.is_alive():
            self._thread.join(timeout=1.0)
        self._on_event({"type": "llm_status", "status": "stopped"})

    def submit(self, text: str):
        normalized = (text or "").strip()
        if not normalized:
            return
        # basic dedupe guard
        if normalized == self._last_text:
            return
        self._last_text = normalized
        # Keep only the newest user phrase to avoid stale backlog.
        while True:
            try:
                queued = self._queue.get_nowait()
                if queued is None:
                    self._queue.put_nowait(None)
                    break
            except queue.Empty:
                break
        try:
            self._queue.put_nowait(normalized)
        except queue.Full:
            try:
                _ = self._queue.get_nowait()
                self._queue.put_nowait(normalized)
            except Exception:
                pass

    def _worker(self):
        while not self._stop.is_set():
            try:
                text = self._queue.get(timeout=0.2)
            except queue.Empty:
                continue
            if text is None:
                break
            try:
                self._on_event({"type": "llm_status", "status": "thinking"})
                raw_content = self._ask_llm(text)
                answer, action = self._parse_llm_output(raw_content)
                is_esp_intent = self._looks_like_esp_intent(text)
                # Safety rule: for ESP intents only 1/2/3 blinks are allowed.
                # If model didn't return an allowed action, force explicit rejection.
                if is_esp_intent and action == "none":
                    answer = "Непонятная команда."
                if action == "none" and self._is_unknown_command_reply(answer) and not is_esp_intent:
                    # Avoid false "unknown command" on regular chat prompts.
                    answer = self._ask_chat_only(text) or answer
                if answer:
                    self._on_event({"type": "llm_answer", "text": answer, "status": "ok"})
                    if action != "none":
                        self._on_event({
                            "type": "esp_action",
                            "action": action,
                            "times": self._action_to_times(action),
                            "status": "ok",
                        })
                    self._on_event({"type": "llm_status", "status": "ready"})
                else:
                    self._on_event({"type": "llm_status", "status": "empty"})
            except Exception as exc:
                self._on_event({"type": "llm_status", "status": f"error: {exc}"})

    @staticmethod
    def _is_unknown_command_reply(reply: str) -> bool:
        normalized = (reply or "").strip().lower()
        return normalized in {"непонятная команда.", "непонятная команда"}

    @staticmethod
    def _looks_like_esp_intent(text: str) -> bool:
        s = (text or "").strip().lower()
        if not s:
            return False
        keywords = (
            "мигни",
            "моргни",
            "моргнуть",
            "светодиод",
            "led",
            "esp",
            "лампоч",
            "blink",
        )
        return any(k in s for k in keywords)

    def _parse_llm_output(self, content: str) -> tuple[str, str]:
        text = (content or "").strip()
        if not text:
            return "", "none"

        # Removes markdown code fences if model wraps JSON.
        fenced = re.match(r"^```(?:json)?\s*(.*?)\s*```$", text, flags=re.IGNORECASE | re.DOTALL)
        if fenced:
            text = fenced.group(1).strip()

        reply = ""
        action = "none"
        try:
            obj = json.loads(text)
            if isinstance(obj, dict):
                reply = str(obj.get("reply", "")).strip()
                action = str(obj.get("action", "none")).strip().lower()
        except Exception:
            # Fallback: keep backward compatibility if model returned plain text.
            reply = text
            action = "none"

        if action not in self._allowed_actions:
            action = "none"
        if not reply:
            reply = "Непонятная команда."
        return reply, action

    @staticmethod
    def _action_to_times(action: str) -> int:
        return {
            "blink_x1": 1,
            "blink_x2": 2,
            "blink_x3": 3,
        }.get(action, 0)

    def _ask_llm(self, text: str) -> str:
        base_payload = {
            "messages": [
                {"role": "system", "content": LLM_SYSTEM_PROMPT},
                {"role": "user", "content": text},
            ],
            "temperature": 0.2,
            "max_tokens": 160,
            "stream": False,
        }
        attempts = []
        if self._model:
            with_model = dict(base_payload)
            with_model["model"] = self._model
            attempts.append(with_model)
        attempts.append(base_payload)

        last_error = "unknown"
        for payload in attempts:
            try:
                body = self._post_json(payload)
                parsed = json.loads(body)
                choices = parsed.get("choices") or []
                if not choices:
                    continue
                message = choices[0].get("message") or {}
                content = (message.get("content") or "").strip()
                if content:
                    return content
            except RuntimeError as exc:
                last_error = str(exc)
                continue
        raise RuntimeError(last_error)

    def _ask_chat_only(self, text: str) -> str:
        base_payload = {
            "messages": [
                {"role": "system", "content": LLM_CHAT_FALLBACK_PROMPT},
                {"role": "user", "content": text},
            ],
            "temperature": 0.2,
            "max_tokens": 160,
            "stream": False,
        }
        attempts = []
        if self._model:
            with_model = dict(base_payload)
            with_model["model"] = self._model
            attempts.append(with_model)
        attempts.append(base_payload)

        for payload in attempts:
            try:
                body = self._post_json(payload)
                parsed = json.loads(body)
                choices = parsed.get("choices") or []
                if not choices:
                    continue
                message = choices[0].get("message") or {}
                content = (message.get("content") or "").strip()
                if content:
                    return content
            except Exception:
                continue
        return ""

    def _post_json(self, payload: dict) -> str:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            self._api_url,
            data=data,
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                return resp.read().decode("utf-8", errors="ignore")
        except urllib.error.HTTPError as exc:
            body = exc.read().decode("utf-8", errors="ignore")
            raise RuntimeError(f"LLM API HTTP {exc.code}: {body}") from exc
        except urllib.error.URLError as exc:
            raise RuntimeError(f"LLM API unavailable: {exc}") from exc


def ensure_vosk_model_dir(model_dir: str, zip_path: str) -> str:
    """
    Ensure Vosk model directory exists.
    Supports auto-extract from zip placed at SERVER/models.
    """
    if os.path.isdir(model_dir):
        return model_dir

    if os.path.isfile(zip_path):
        print(f"[ASR] Found zip model, extracting: {zip_path}")
        try:
            models_root = os.path.dirname(model_dir)
            os.makedirs(models_root, exist_ok=True)
            with zipfile.ZipFile(zip_path, "r") as zf:
                zf.extractall(models_root)
            print(f"[ASR] Extracted zip model to: {models_root}")
        except Exception as exc:
            print(f"[ASR] Failed to extract zip model: {exc}")

    return model_dir


# --- Генерация сертификата если его нет ---
def generate_self_signed_cert():
    if os.path.exists(CERT_FILE) and os.path.exists(KEY_FILE):
        return

    key = rsa.generate_private_key(
        public_exponent=65537,
        key_size=2048,
        backend=default_backend()
    )

    subject = issuer = x509.Name([
        x509.NameAttribute(NameOID.COUNTRY_NAME, u"RU"),
        x509.NameAttribute(NameOID.STATE_OR_PROVINCE_NAME, u"Local"),
        x509.NameAttribute(NameOID.LOCALITY_NAME, u"Local"),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, u"Local Dev"),
        x509.NameAttribute(NameOID.COMMON_NAME, u"192.168.1.68"),
    ])

    cert = x509.CertificateBuilder().subject_name(
        subject
    ).issuer_name(
        issuer
    ).public_key(
        key.public_key()
    ).serial_number(
        x509.random_serial_number()
    ).not_valid_before(
        datetime.datetime.now(datetime.UTC)
    ).not_valid_after(
        datetime.datetime.now(datetime.UTC) + datetime.timedelta(days=365)
    ).add_extension(
        x509.SubjectAlternativeName([
            x509.DNSName(u"localhost"),
            x509.DNSName(u"192.168.1.68"),
        ]),
        critical=False,
    ).sign(key, hashes.SHA256(), default_backend())

    with open(KEY_FILE, "wb") as f:
        f.write(key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.TraditionalOpenSSL,
            encryption_algorithm=serialization.NoEncryption(),
        ))

    with open(CERT_FILE, "wb") as f:
        f.write(cert.public_bytes(serialization.Encoding.PEM))


# --- WebRTC логика ---
async def index(request):
    return web.FileResponse(os.path.join(BASE_DIR, "client.html"))


async def offer(request):
    params = await request.json()
    offer = RTCSessionDescription(sdp=params["sdp"], type=params["type"])

    pc = RTCPeerConnection()
    pcs.add(pc)

    processor = request.app["emotion_processor"]
    emotion_classifier = request.app["emotion_classifier"]
    fallback_detector = request.app["fallback_face_detector"]
    yolo_disabled_logged = False
    control_channel = None
    loop = asyncio.get_running_loop()

    def send_control(payload: dict):
        if control_channel is not None and control_channel.readyState == "open":
            control_channel.send(json.dumps(payload, ensure_ascii=False))

    def send_control_threadsafe(payload: dict):
        loop.call_soon_threadsafe(send_control, payload)

    llm_responder = LocalLlamaResponder(LLM_API_URL, LLM_MODEL, send_control_threadsafe)
    llm_responder.start()

    def on_asr_event(payload: dict):
        send_control_threadsafe(payload)
        if payload.get("type") == "asr_final":
            llm_responder.submit(payload.get("text", ""))

    @pc.on("datachannel")
    def on_datachannel(channel):
        nonlocal control_channel
        control_channel = channel
        print(f"[DataChannel] Канал получен: {channel.label}")

        @channel.on("open")
        def on_open():
            print(f"[DataChannel] Открыт: {channel.label}")
            send_control({"type": "asr_status", "status": "connecting"})

        @channel.on("close")
        def on_close():
            print(f"[DataChannel] Закрыт: {channel.label}")

        @channel.on("message")
        def on_message(message):
            print(f"[DataChannel] Сообщение от Android: {message}")

    @pc.on("track")
    async def on_track(track):
        nonlocal yolo_disabled_logged
        print("Получен трек:", track.kind)
        if track.kind == "audio":
            resampler = av.audio.resampler.AudioResampler(format="s16", layout="mono", rate=16000)
            transcriber = VoskTranscriber(VOSK_MODEL_DIR, on_asr_event)
            transcriber.start()
            try:
                while True:
                    try:
                        frame = await track.recv()
                    except MediaStreamError:
                        print("[Audio] Поток завершен")
                        break
                    resampled = resampler.resample(frame)
                    if resampled is None:
                        continue
                    frame_list = resampled if isinstance(resampled, list) else [resampled]
                    for rframe in frame_list:
                        pcm = rframe.to_ndarray().astype(np.int16).tobytes()
                        transcriber.feed_pcm16(pcm)
            finally:
                transcriber.stop()
                llm_responder.stop()
            return

        if track.kind != "video":
            print(f"[Track] Unsupported kind: {track.kind}")
            return

        loop = asyncio.get_running_loop()
        inference_executor = concurrent.futures.ThreadPoolExecutor(max_workers=1)
        inference_future = None
        infer_interval = 1.0 / max(1.0, DETECTION_FPS)
        emit_interval = 1.0 / max(1.0, CONTROL_EMIT_FPS)
        display_interval = 1.0 / max(1.0, DISPLAY_FPS)
        last_submit_ts = 0.0
        last_emit_ts = 0.0
        last_display_ts = 0.0
        last_detection_ts = 0.0
        payload_cache = {
            "emotion": "unknown",
            "confidence": 0.0,
            "detections": [],
        }

        cv2.namedWindow("WebRTC Stream", cv2.WINDOW_NORMAL)
        cv2.resizeWindow("WebRTC Stream", WINDOW_W, WINDOW_H)

        try:
            while True:
                try:
                    frame = await track.recv()
                except MediaStreamError:
                    print("[Track] Поток завершен")
                    break

                img = frame.to_ndarray(format="bgr24")
                now = time.time()

                if inference_future is not None and inference_future.done():
                    try:
                        _, new_payload = inference_future.result()
                        if new_payload.get("detections"):
                            payload_cache = new_payload
                            last_detection_ts = now
                        elif now - last_detection_ts > DETECTION_HOLD_SECS:
                            payload_cache = new_payload
                    except Exception as exc:
                        print(f"[Infer] worker error: {exc}")
                    finally:
                        inference_future = None

                if inference_future is None and (now - last_submit_ts) >= infer_interval:
                    frame_for_infer = img.copy()
                    if processor is not None:
                        inference_future = loop.run_in_executor(
                            inference_executor,
                            processor.process_frame,
                            frame_for_infer,
                        )
                    else:
                        if not yolo_disabled_logged:
                            print("[YOLO] Отключен: модель не загрузилась, используется fallback-детектор лиц")
                            yolo_disabled_logged = True
                        if fallback_detector is not None:
                            inference_future = loop.run_in_executor(
                                inference_executor,
                                fallback_detector.detect_and_annotate,
                                frame_for_infer,
                                emotion_classifier,
                            )
                        else:
                            inference_future = loop.run_in_executor(
                                inference_executor,
                                lambda frm: (
                                    frm,
                                    {"emotion": "unknown", "confidence": 0.0, "detections": []},
                                ),
                                frame_for_infer,
                            )
                    last_submit_ts = now

                if now - last_display_ts >= display_interval:
                    draw_payload_overlay(img, payload_cache)
                    cv2.imshow("WebRTC Stream", img)
                    last_display_ts = now

                if now - last_emit_ts >= emit_interval:
                    emotion = payload_cache["emotion"]
                    confidence = payload_cache["confidence"]
                    detections = payload_cache.get("detections", [])
                    face_x = None
                    face_y = None
                    face_w = None
                    face_h = None
                    if detections:
                        best = max(detections, key=lambda d: float(d.get("confidence", 0.0)))
                        bbox = best.get("bbox", [])
                        if len(bbox) == 4:
                            x1, y1, x2, y2 = bbox
                            width = max(1, img.shape[1])
                            height = max(1, img.shape[0])
                            center_x = (float(x1) + float(x2)) * 0.5
                            center_y = (float(y1) + float(y2)) * 0.5
                            face_x = max(0.0, min(1.0, center_x / float(width)))
                            face_y = max(0.0, min(1.0, center_y / float(height)))
                            face_w = max(0.0, min(1.0, (float(x2) - float(x1)) / float(width)))
                            face_h = max(0.0, min(1.0, (float(y2) - float(y1)) / float(height)))
                    print(
                        f"[YOLO] emotion={emotion}, confidence={confidence}, "
                        f"detections={payload_cache['detections']}"
                    )
                    send_control({
                        "type": "emotion",
                        "emotion": emotion,
                        "confidence": confidence,
                        "face_x": face_x,
                        "face_y": face_y,
                        "face_w": face_w,
                        "face_h": face_h
                    })
                    last_emit_ts = now

                if cv2.waitKey(1) == 27:
                    break
        finally:
            if inference_future is not None and not inference_future.done():
                inference_future.cancel()
            inference_executor.shutdown(wait=False, cancel_futures=True)
            llm_responder.stop()

    await pc.setRemoteDescription(offer)
    answer = await pc.createAnswer()
    await pc.setLocalDescription(answer)

    return web.json_response({
        "sdp": pc.localDescription.sdp,
        "type": pc.localDescription.type
    })


# --- Запуск ---
generate_self_signed_cert()

ssl_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ssl_context.load_cert_chain(CERT_FILE, KEY_FILE)

VOSK_MODEL_DIR = ensure_vosk_model_dir(VOSK_MODEL_DIR, VOSK_MODEL_ZIP)
if VOSK_AVAILABLE:
    if os.path.isdir(VOSK_MODEL_DIR):
        print(f"[ASR] Vosk ready. Model dir: {VOSK_MODEL_DIR}")
    else:
        print(f"[ASR] Vosk model directory is missing: {VOSK_MODEL_DIR}")
        print(f"[ASR] Put model folder there or zip at: {VOSK_MODEL_ZIP}")
else:
    print("[ASR] Vosk package is not available. Run: pip install vosk")

app = web.Application()
try:
    app["emotion_classifier"] = EmotionClassifier(EMOTION_MODEL_FILE)
except Exception as exc:
    app["emotion_classifier"] = None
    print(f"[Emotion] Failed to load ONNX emotion model '{EMOTION_MODEL_FILE}': {exc}")
    print("[Emotion] Server will use fallback 'happy/unknown' behavior.")
try:
    app["emotion_processor"] = EmotionProcessor(MODEL_FILE, emotion_classifier=app["emotion_classifier"])
    print(f"[YOLO] Model loaded: {MODEL_FILE}")
except Exception as exc:
    app["emotion_processor"] = None
    print(f"[YOLO] Failed to load model '{MODEL_FILE}': {exc}")
    print("[YOLO] Server will continue with fallback face detector.")
try:
    app["fallback_face_detector"] = FacePresenceDetector(CASCADE_FILE)
    print(f"[Fallback] Haar cascade loaded: {CASCADE_FILE}")
except Exception as exc:
    app["fallback_face_detector"] = None
    print(f"[Fallback] Failed to load Haar cascade '{CASCADE_FILE}': {exc}")
    print("[Fallback] Server will continue in passthrough mode (raw frames + unknown commands).")
app.router.add_get("/", index)
app.router.add_get("/client.html", index)
app.router.add_post("/offer", offer)

web.run_app(app, host="0.0.0.0", port=8443, ssl_context=ssl_context)
