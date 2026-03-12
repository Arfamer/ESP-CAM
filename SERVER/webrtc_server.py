import asyncio
import concurrent.futures
import datetime
import os
import ssl
import threading
import time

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
DETECTION_FPS = 8.0


class EmotionClassifier:
    """Классификатор эмоций по кропу лица (ONNX через OpenCV DNN)."""

    def __init__(self, model_path: str):
        if not os.path.exists(model_path):
            raise FileNotFoundError(f"Emotion model file not found: {model_path}")
        self._net = cv2.dnn.readNetFromONNX(model_path)
        self._lock = threading.Lock()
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
        if face_bgr is None or face_bgr.size == 0:
            return "unknown", 0.0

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
            if emotion_classifier is not None:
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
    output = frame_bgr.copy()
    detections = payload.get("detections", []) if payload else []
    for det in detections:
        bbox = det.get("bbox", [])
        if len(bbox) != 4:
            continue
        x1, y1, x2, y2 = map(int, bbox)
        label = str(det.get("label", "unknown"))
        conf = float(det.get("confidence", 0.0))
        cv2.rectangle(output, (x1, y1), (x2, y2), (60, 220, 80), 2)
        cv2.putText(
            output,
            f"{label} {conf:.2f}",
            (x1, max(20, y1 - 8)),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.5,
            (255, 255, 255),
            1,
            cv2.LINE_AA,
        )
    return output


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

    @pc.on("datachannel")
    def on_datachannel(channel):
        nonlocal control_channel
        control_channel = channel
        print(f"[DataChannel] Канал получен: {channel.label}")

        @channel.on("open")
        def on_open():
            print(f"[DataChannel] Открыт: {channel.label}")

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
        loop = asyncio.get_running_loop()
        inference_executor = concurrent.futures.ThreadPoolExecutor(max_workers=1)
        inference_future = None
        infer_interval = 1.0 / max(1.0, DETECTION_FPS)
        last_submit_ts = 0.0
        last_emit_ts = 0.0
        payload_cache = {
            "emotion": "unknown",
            "confidence": 0.0,
            "detections": [],
        }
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
                        _, payload_cache = inference_future.result()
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

                processed = draw_payload_overlay(img, payload_cache)
                cv2.imshow("WebRTC Stream", processed)

                if now - last_emit_ts >= 0.5:
                    emotion = payload_cache["emotion"]
                    confidence = payload_cache["confidence"]
                    print(
                        f"[YOLO] emotion={emotion}, confidence={confidence}, "
                        f"detections={payload_cache['detections']}"
                    )
                    if control_channel is not None and control_channel.readyState == "open":
                        control_channel.send(emotion)
                    last_emit_ts = now

                if cv2.waitKey(1) == 27:
                    break
        finally:
            if inference_future is not None and not inference_future.done():
                inference_future.cancel()
            inference_executor.shutdown(wait=False, cancel_futures=True)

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