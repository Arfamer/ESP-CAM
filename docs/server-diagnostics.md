# Диагностика ESP CAM на Windows

## Если серверы не запускаются

1. Из корневой папки запусти `install_windows_dependencies.bat`, если зависимости ещё не установлены
2. Сверь расположение моделей с таблицей в [README](../README.md)
3. Запусти `start_all_servers.bat` и проверь сообщения в двух окнах: LLM Server и WebRTC Server

## Как разобрать ошибку

| Сообщение | Что проверить |
| --- | --- |
| `No suitable Python runtime found` или `missing required modules` | Завершилась ли установка зависимостей и какой Python выбрал сценарий |
| `llama-server.exe not found` или `GGUF model file not found` | На месте ли исполняемый файл llama.cpp и модель GGUF из таблицы в README |
| `Failed to load Vosk model` | Полностью ли распакована модель Vosk в каталог, указанный в консоли |

## Как проверить связь

После запуска проверь из PowerShell, что порты отвечают на компьютере с сервером:

```powershell
Test-NetConnection 127.0.0.1 -Port 8080
Test-NetConnection 127.0.0.1 -Port 8443
```

`TcpTestSucceeded: True` подтверждает соединение с портом, но не работу видео. Для проверки видеопотока открой Android-приложение и подключись к WebRTC-серверу по адресу компьютера в локальной сети. Порт 8080 используется локальным LLM-сервером; для приложения нужен HTTPS-порт 8443.
