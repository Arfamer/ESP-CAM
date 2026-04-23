@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul

REM ---------------------------------------------------------------------------
REM ESP CAM - launch all local services:
REM 1) llama.cpp OpenAI-compatible server (port 8080)
REM 2) Python WebRTC server (HTTPS 8443)
REM ---------------------------------------------------------------------------

set "ROOT_DIR=%~dp0"
if "%ROOT_DIR:~-1%"=="\" set "ROOT_DIR=%ROOT_DIR:~0,-1%"
set "SERVER_DIR=%ROOT_DIR%\SERVER"
set "MODELS_DIR=%SERVER_DIR%\models"
set "PYTHON_EXE_MANUAL=C:\Users\Admin\AppData\Local\Programs\Python\Python313\python.exe"
set "PYTHON_EXE="
set "PYTHON_REASON="
set "PYTHON_FALLBACK="
set "PYTHON_FALLBACK_REASON="
set "PYTHON_POSE_WARN="

call :resolve_python
if not defined PYTHON_EXE (
    echo [ERROR] No suitable Python runtime found.
    echo [HINT] Run install_windows_dependencies.bat first.
    pause
    exit /b 1
)

set "LLAMA_EXE="
if exist "%MODELS_DIR%\llama-b8322-bin-win-cpu-x64\llama-server.exe" (
    set "LLAMA_EXE=%MODELS_DIR%\llama-b8322-bin-win-cpu-x64\llama-server.exe"
) else if exist "%MODELS_DIR%\llama-server.exe" (
    set "LLAMA_EXE=%MODELS_DIR%\llama-server.exe"
)

if "%LLAMA_EXE%"=="" (
    echo [ERROR] llama-server.exe not found.
    echo Expected at:
    echo   %MODELS_DIR%\llama-b8322-bin-win-cpu-x64\llama-server.exe
    echo or
    echo   %MODELS_DIR%\llama-server.exe
    pause
    exit /b 1
)

set "QWEN_MODEL="
for /r "%MODELS_DIR%" %%F in (*qwen*.gguf) do (
    if not defined QWEN_MODEL set "QWEN_MODEL=%%~fF"
)
if not defined QWEN_MODEL (
    for /r "%MODELS_DIR%" %%F in (*.gguf) do (
        if not defined QWEN_MODEL set "QWEN_MODEL=%%~fF"
    )
)
if not defined QWEN_MODEL (
    echo [ERROR] GGUF model file not found in:
    echo   %MODELS_DIR%
    echo Put your Qwen GGUF model into SERVER\models\...
    pause
    exit /b 1
)

echo [INFO] ROOT: %ROOT_DIR%
echo [INFO] LLAMA: %LLAMA_EXE%
echo [INFO] MODEL: %QWEN_MODEL%
echo [INFO] PYTHON: %PYTHON_EXE%
echo [INFO] PYTHON source: %PYTHON_REASON%
if defined PYTHON_POSE_WARN echo [WARN] %PYTHON_POSE_WARN%
echo.

REM LLM path workaround for non-ASCII Windows paths:
REM 1) Prefer temporary ASCII junction
REM 2) Fallback to short (8.3) paths
set "SERVER_DIR_RUN=%SERVER_DIR%"
set "LLAMA_EXE_RUN=%LLAMA_EXE%"
set "QWEN_MODEL_RUN=%QWEN_MODEL%"

set "ASCII_LINK_ROOT=%TEMP%\ESP_CAM_ASCII_LINK"
set "ASCII_SERVER_DIR=%ASCII_LINK_ROOT%\SERVER"

if not exist "%ASCII_LINK_ROOT%" mkdir "%ASCII_LINK_ROOT%" >nul 2>nul
if exist "%ASCII_SERVER_DIR%" rmdir "%ASCII_SERVER_DIR%" >nul 2>nul

mklink /J "%ASCII_SERVER_DIR%" "%SERVER_DIR%" >nul 2>nul
if exist "%ASCII_SERVER_DIR%" (
    set "SERVER_DIR_RUN=%ASCII_SERVER_DIR%"
    set "LLAMA_EXE_RUN="
    if exist "%ASCII_SERVER_DIR%\models\llama-b8322-bin-win-cpu-x64\llama-server.exe" (
        set "LLAMA_EXE_RUN=%ASCII_SERVER_DIR%\models\llama-b8322-bin-win-cpu-x64\llama-server.exe"
    ) else if exist "%ASCII_SERVER_DIR%\models\llama-server.exe" (
        set "LLAMA_EXE_RUN=%ASCII_SERVER_DIR%\models\llama-server.exe"
    )

    set "QWEN_MODEL_RUN="
    for /r "%ASCII_SERVER_DIR%\models" %%F in (*qwen*.gguf) do (
        if not defined QWEN_MODEL_RUN set "QWEN_MODEL_RUN=%%~fF"
    )
    if not defined QWEN_MODEL_RUN (
        for /r "%ASCII_SERVER_DIR%\models" %%F in (*.gguf) do (
            if not defined QWEN_MODEL_RUN set "QWEN_MODEL_RUN=%%~fF"
        )
    )

    if not defined LLAMA_EXE_RUN set "LLAMA_EXE_RUN=%LLAMA_EXE%"
    if not defined QWEN_MODEL_RUN set "QWEN_MODEL_RUN=%QWEN_MODEL%"
    echo [INFO] LLM path mode: ASCII junction
) else (
    for %%I in ("%SERVER_DIR%") do set "SERVER_DIR_SHORT=%%~sI"
    for %%I in ("%LLAMA_EXE%") do set "LLAMA_EXE_SHORT=%%~sI"
    for %%I in ("%QWEN_MODEL%") do set "QWEN_MODEL_SHORT=%%~sI"
    if exist "%SERVER_DIR_SHORT%" set "SERVER_DIR_RUN=%SERVER_DIR_SHORT%"
    if exist "%LLAMA_EXE_SHORT%" set "LLAMA_EXE_RUN=%LLAMA_EXE_SHORT%"
    if exist "%QWEN_MODEL_SHORT%" set "QWEN_MODEL_RUN=%QWEN_MODEL_SHORT%"
    echo [WARN] ASCII junction not available, using short/original paths
)

echo [INFO] LLAMA(run): %LLAMA_EXE_RUN%
echo [INFO] MODEL(run): %QWEN_MODEL_RUN%
echo [INFO] SERVER(run): %SERVER_DIR_RUN%
echo.

REM Validate selected Python runtime dependencies
"%PYTHON_EXE%" -c "import av, cv2, numpy, aiohttp, aiortc, cryptography, ultralytics, vosk" >nul 2>nul
if errorlevel 1 (
    echo [ERROR] Selected Python runtime is missing required modules.
    echo [HINT] Run install_windows_dependencies.bat first.
    pause
    exit /b 1
)

set "VOSK_MODEL_DIR_RUN=%SERVER_DIR_RUN%\models\vosk-model-small-ru-0.22"
"%PYTHON_EXE%" -c "from vosk import Model; Model(r'%VOSK_MODEL_DIR_RUN%')" >nul 2>nul
if errorlevel 1 (
    echo [ERROR] Failed to load Vosk model from:
    echo   %VOSK_MODEL_DIR_RUN%
    echo [HINT] Ensure vosk-model-small-ru-0.22 exists in SERVER\models
    pause
    exit /b 1
)

REM Free ports if previous server instances are still running
for %%P in (8080 8443) do (
    for /f "tokens=5" %%A in ('netstat -ano ^| findstr /R /C:":%%P .*LISTENING"') do (
        if not "%%A"=="0" (
            echo [INFO] Port %%P is busy by PID %%A. Stopping...
            taskkill /PID %%A /F >nul 2>nul
        )
    )
)

REM LLM server window
set "LLM_RUN_BAT=%TEMP%\esp_cam_run_llm.bat"
(
    echo @echo off
    echo chcp 65001 ^>nul
    echo "%LLAMA_EXE_RUN%" -m "%QWEN_MODEL_RUN%" --host 127.0.0.1 --port 8080 --alias qwen2.5-1.5b-instruct
    echo set "EXIT_CODE=%%ERRORLEVEL%%"
    echo echo.
    echo echo [INFO] llama-server exited with code %%EXIT_CODE%%
    echo echo Press any key to close this window...
    echo pause ^>nul
) > "%LLM_RUN_BAT%"
start "ESP CAM - LLM Server" /D "%SERVER_DIR_RUN%" cmd /k ""%LLM_RUN_BAT%""

REM Small delay so Python server connects to a warming-up LLM process
timeout /t 2 >nul

REM WebRTC server window
start "ESP CAM - WebRTC Server" /D "%SERVER_DIR_RUN%" cmd /k ^
""%PYTHON_EXE%" webrtc_server.py"

echo [OK] Both server windows were started.
echo If something fails, check logs in each opened console window.
exit /b 0

:resolve_python
call :try_python "%SERVER_DIR%\.venv\Scripts\python.exe" "SERVER_.venv"
if defined PYTHON_EXE exit /b 0

call :try_python "%ROOT_DIR%\.venv\Scripts\python.exe" "ROOT_.venv"
if defined PYTHON_EXE exit /b 0

if exist "%PYTHON_EXE_MANUAL%" (
    call :try_python "%PYTHON_EXE_MANUAL%" "MANUAL_313"
    if defined PYTHON_EXE exit /b 0
)

for %%V in (3.13 3.12 3.11) do (
    for /f "usebackq delims=" %%P in (`py -%%V -c "import sys; print(sys.executable)" 2^>nul`) do (
        call :try_python "%%~fP" "py_%%V"
        if defined PYTHON_EXE goto :resolve_done
    )
)

:resolve_done
if not defined PYTHON_EXE if defined PYTHON_FALLBACK (
    set "PYTHON_EXE=%PYTHON_FALLBACK%"
    set "PYTHON_REASON=%PYTHON_FALLBACK_REASON%"
    set "PYTHON_POSE_WARN=Selected runtime lacks Pose26 support. Face YOLO model may fail and fallback detector will be used."
)
exit /b 0

:try_python
set "CAND=%~1"
set "WHY=%~2"
if "%CAND%"=="" exit /b 1
if not exist "%CAND%" exit /b 1

"%CAND%" -c "import av, cv2, numpy, aiohttp, aiortc, cryptography, ultralytics, vosk" >nul 2>nul
if errorlevel 1 exit /b 1

"%CAND%" -c "import ultralytics.nn.modules.head as h,sys; sys.exit(0 if hasattr(h,'Pose26') else 7)" >nul 2>nul
if errorlevel 1 (
    if not defined PYTHON_FALLBACK (
        set "PYTHON_FALLBACK=%CAND%"
        set "PYTHON_FALLBACK_REASON=%WHY%"
    )
    exit /b 0
)

if not defined PYTHON_EXE (
    set "PYTHON_EXE=%CAND%"
    set "PYTHON_REASON=%WHY%"
)
exit /b 0
