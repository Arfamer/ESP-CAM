# ESP CAM

Проект Android + Python (WebRTC/YOLO/ASR/LLM) для стриминга с камеры, распознавания лица/эмоции, управления анимацией и ESP.

## Важно про GitHub

В репозиторий **не загружаются тяжёлые модели и бинарники**.  
После клона их нужно скачать вручную и положить в нужные пути.

## Какие модели нужно скачать

| Назначение | Что скачать | Куда положить |
|---|---|---|
| LLM (llama-server) | `qwen2.5-1.5b-instruct-q4_k_m.gguf` (или другой совместимый `.gguf`) | `SERVER/models/` |
| Runtime LLM | Папка бинарников `llama-b8322-bin-win-cpu-x64` (внутри должен быть `llama-server.exe`) | `SERVER/models/llama-b8322-bin-win-cpu-x64/` |
| ASR (Vosk RU) | `vosk-model-small-ru-0.22` (папка модели) | `SERVER/models/vosk-model-small-ru-0.22/` |
| Face detection (YOLO) | `yolo26n-face.pt` | `SERVER/yolo26n-face.pt` |
| Emotion model (ONNX) | `facial_expression_recognition_mobilefacenet_2022july.onnx` | `SERVER/facial_expression_recognition_mobilefacenet_2022july.onnx` |

## Быстрый запуск

1. Установить зависимости:
   - `install_windows_dependencies.bat`
2. Убедиться, что модели лежат в путях выше.
3. Запустить серверы:
   - `start_all_servers.bat`
4. Открыть Android-проект:
   - `Android/` в Android Studio.

## Примечание

Если какой-то файл модели отсутствует, серверы запускаются с ошибкой и в консоли будет указан недостающий путь.

Если запуск не удался, см. [диагностику на Windows](docs/server-diagnostics.md).
