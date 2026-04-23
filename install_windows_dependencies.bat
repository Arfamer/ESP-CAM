@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul

set "ROOT_DIR=%~dp0"
if "%ROOT_DIR:~-1%"=="\" set "ROOT_DIR=%ROOT_DIR:~0,-1%"

set "ANDROID_DIR=%ROOT_DIR%\Android"
set "SERVER_DIR=%ROOT_DIR%\SERVER"
set "REQ_FILE=%SERVER_DIR%\requirements.txt"
set "VENV_DIR=%SERVER_DIR%\.venv"
set "VENV_PY=%VENV_DIR%\Scripts\python.exe"
set "INSTALL_ANDROID_STUDIO=0"
set "BUILD_ANDROID=0"
set "FORCE_REINSTALL=0"
set "LOCK_FILE=%TEMP%\esp_cam_install.lock"

for %%A in (%*) do (
    if /I "%%~A"=="-InstallAndroidStudio" set "INSTALL_ANDROID_STUDIO=1"
    if /I "%%~A"=="/InstallAndroidStudio" set "INSTALL_ANDROID_STUDIO=1"
    if /I "%%~A"=="-BuildAndroid" set "BUILD_ANDROID=1"
    if /I "%%~A"=="/BuildAndroid" set "BUILD_ANDROID=1"
    if /I "%%~A"=="-ForceReinstall" set "FORCE_REINSTALL=1"
    if /I "%%~A"=="/ForceReinstall" set "FORCE_REINSTALL=1"
)

if exist "%LOCK_FILE%" (
    echo [ERROR] Installer is already running in another window.
    echo [HINT] Close previous installer window and retry.
    pause
    exit /b 1
)
echo lock>%LOCK_FILE%

call :step "Checking project structure"
if not exist "%ANDROID_DIR%" (
    echo [ERROR] Android folder not found: %ANDROID_DIR%
    goto :fail
)
if not exist "%SERVER_DIR%" (
    echo [ERROR] SERVER folder not found: %SERVER_DIR%
    goto :fail
)
if not exist "%REQ_FILE%" (
    echo [ERROR] requirements.txt not found: %REQ_FILE%
    goto :fail
)
echo [OK] Project structure is valid

call :step "Installing system dependencies (winget)"
call :install_winget Microsoft.OpenJDK.17 EclipseAdoptium.Temurin.17.JDK
if not "%ERRORLEVEL%"=="0" echo [WARN] Continuing without winget-installed JDK.
call :install_winget Microsoft.VCRedist.2015+.x64
if not "%ERRORLEVEL%"=="0" echo [WARN] Continuing without winget-installed VC++ Redistributable.
if "%INSTALL_ANDROID_STUDIO%"=="1" (
    call :install_winget Google.AndroidStudio
    if not "!ERRORLEVEL!"=="0" echo [WARN] Continuing without winget-installed Android Studio.
)

call :step "Selecting Python (3.13/3.12/3.11)"
set "PYTHON_CMD="
set "PYTHON_EXE="
set "PY_VER="
call :resolve_python
if not defined PYTHON_CMD (
    echo [ERROR] Python 3.11, 3.12 or 3.13 not found.
    echo [HINT] Install Python 3.13 and restart terminal.
    goto :fail
)
echo [OK] Python command: %PYTHON_CMD%
echo [OK] Python exe: %PYTHON_EXE%

call :step "Preparing project virtual environment"
set "VENV_VER="
if exist "%VENV_PY%" (
    for /f %%V in ('"%VENV_PY%" -c "import sys; print(f'{sys.version_info.major}.{sys.version_info.minor}')" 2^>nul') do set "VENV_VER=%%V"
)
if defined VENV_VER if not "!VENV_VER!"=="!PY_VER!" (
    echo [WARN] Existing venv uses Python !VENV_VER!, selected !PY_VER!.
    echo [INFO] Recreating venv for consistency.
    rmdir /s /q "%VENV_DIR%"
)

if not exist "%VENV_DIR%" (
    %PYTHON_CMD% -m venv "%VENV_DIR%" || goto :fail
    echo [OK] Created venv: %VENV_DIR%
) else (
    echo [OK] Venv already exists: %VENV_DIR%
)

call :step "Checking Python packages in venv"
if "%FORCE_REINSTALL%"=="0" (
    call :check_imports "%VENV_PY%"
    if "!ERRORLEVEL!"=="0" (
        echo [OK] Required packages already installed in venv. Skipping pip install.
        goto :after_python_install
    )
    echo [INFO] Missing packages detected in venv. Installing dependencies...
) else (
    echo [INFO] Force reinstall requested.
)

call :step "Installing Python server dependencies"
"%VENV_PY%" -m pip install --upgrade pip "setuptools<82" wheel || goto :fail
call :install_av_binary || goto :fail
"%VENV_PY%" -m pip install --only-binary av -r "%REQ_FILE%" || goto :fail
call :check_imports "%VENV_PY%" || goto :fail
echo [OK] Python dependencies installed

:after_python_install
call :step "Checking server model files"
call :ensure_vosk_model || goto :fail

if exist "%SERVER_DIR%\yolo26n-face.pt" (
    echo [OK] Found: %SERVER_DIR%\yolo26n-face.pt
) else (
    echo [WARN] Missing: %SERVER_DIR%\yolo26n-face.pt
)
if exist "%SERVER_DIR%\facial_expression_recognition_mobilefacenet_2022july.onnx" (
    echo [OK] Found: %SERVER_DIR%\facial_expression_recognition_mobilefacenet_2022july.onnx
) else (
    echo [WARN] Missing: %SERVER_DIR%\facial_expression_recognition_mobilefacenet_2022july.onnx
)

if exist "%SERVER_DIR%\models\llama-b8322-bin-win-cpu-x64\llama-server.exe" (
    echo [OK] llama-server.exe found
) else if exist "%SERVER_DIR%\models\llama-server.exe" (
    echo [OK] llama-server.exe found
) else (
    echo [WARN] llama-server.exe not found ^(required for local LLM^)
)

set "HAS_GGUF="
for /r "%SERVER_DIR%\models" %%G in (*.gguf) do (
    set "HAS_GGUF=1"
    echo [OK] GGUF model found: %%G
    goto :gguf_done
)
:gguf_done
if not defined HAS_GGUF echo [WARN] GGUF model not found ^(required for local LLM^)

call :step "Configuring Android toolchain"
call :ensure_java_home
java -version >nul 2>nul
if not "%ERRORLEVEL%"=="0" (
    echo [WARN] Java not detected in PATH. Install JDK 17 if Android build fails.
)
set "SDK_PATH=%ANDROID_SDK_ROOT%"
if not defined SDK_PATH set "SDK_PATH=%ANDROID_HOME%"
if not defined SDK_PATH set "SDK_PATH=%LOCALAPPDATA%\Android\Sdk"
if not exist "%SDK_PATH%" (
    echo [WARN] Android SDK not found at: %SDK_PATH%
    echo [WARN] Open Android Studio ^> SDK Manager, install SDK, then rerun script.
) else (
    set "SDK_PATH_FWD=%SDK_PATH:\=/%"
    (
        echo sdk.dir=%SDK_PATH_FWD%
    ) > "%ANDROID_DIR%\local.properties"
    echo [OK] Updated local.properties: %ANDROID_DIR%\local.properties
)

if "%BUILD_ANDROID%"=="1" (
    call :step "Building Android Debug APK"
    pushd "%ANDROID_DIR%" || goto :fail
    call gradlew.bat :app:assembleDebug
    set "BUILD_CODE=%ERRORLEVEL%"
    popd
    if not "%BUILD_CODE%"=="0" goto :fail
    echo [OK] Android build finished
)

call :step "Done"
echo 1^) Start servers: %ROOT_DIR%\start_all_servers.bat
echo 2^) Open Android project in Android Studio: %ANDROID_DIR%
echo 3^) If you used -BuildAndroid, APK: %ANDROID_DIR%\app\build\outputs\apk\debug\app-debug.apk
echo.
echo [OK] Installation finished successfully.
if exist "%LOCK_FILE%" del /f /q "%LOCK_FILE%" >nul 2>nul
pause
exit /b 0

:resolve_python
for %%V in (3.13 3.12 3.11) do (
    if not defined PYTHON_CMD (
        py -%%V -c "import sys; print(sys.executable)" >nul 2>nul
        if "!ERRORLEVEL!"=="0" (
            set "PYTHON_CMD=py -%%V"
            set "PY_VER=%%V"
        )
    )
)

if not defined PYTHON_CMD (
    for /f %%V in ('python -c "import sys; print(f'{sys.version_info.major}.{sys.version_info.minor}')" 2^>nul') do set "PY_VER=%%V"
    if "!PY_VER!"=="3.11" set "PYTHON_CMD=python"
    if "!PY_VER!"=="3.12" set "PYTHON_CMD=python"
    if "!PY_VER!"=="3.13" set "PYTHON_CMD=python"
)

if defined PYTHON_CMD (
    for /f "usebackq delims=" %%P in (`%PYTHON_CMD% -c "import sys; print(sys.executable)" 2^>nul`) do set "PYTHON_EXE=%%P"
)
exit /b 0

:check_imports
set "CHECK_PY=%~1"
if "%CHECK_PY%"=="" exit /b 1
if not exist "%CHECK_PY%" exit /b 1
"%CHECK_PY%" -c "import av, cv2, numpy, aiohttp, aiortc, cryptography, ultralytics, vosk; print('imports-ok')" >nul 2>nul
if errorlevel 1 exit /b 1
exit /b 0

:install_av_binary
echo [INFO] Ensuring binary PyAV wheel...
echo [INFO] This may take a minute on first run.
"%VENV_PY%" -m pip install --only-binary=:all: --prefer-binary --timeout 60 --retries 2 "av>=14.2,<15"
if "%ERRORLEVEL%"=="0" (
    echo [OK] PyAV installed from wheel
    exit /b 0
)
echo [WARN] Could not install PyAV from generic constraint.
echo [WARN] Retrying with av==14.2.0...
"%VENV_PY%" -m pip install --only-binary=:all: --prefer-binary --timeout 60 --retries 2 "av==14.2.0"
if "%ERRORLEVEL%"=="0" (
    echo [OK] PyAV pinned to 14.2.0
    exit /b 0
)
echo [ERROR] Failed to install PyAV wheel.
echo [HINT] Ensure Python is 3.11/3.12/3.13 and internet access is available.
exit /b 1

:install_winget
where winget >nul 2>nul
if not "%ERRORLEVEL%"=="0" (
    echo [WARN] winget not found. Install system dependencies manually.
    exit /b 1
)

for %%I in (%*) do (
    winget list --id %%I --exact --source winget >nul 2>nul
    if "!ERRORLEVEL!"=="0" (
        echo [OK] Already installed: %%I
        exit /b 0
    )
)

for %%I in (%*) do (
    echo [INFO] Trying to install: %%I
    winget install --id %%I --exact --source winget --accept-source-agreements --accept-package-agreements --disable-interactivity --silent >nul 2>nul
    if "!ERRORLEVEL!"=="0" (
        echo [OK] Installed: %%I
        exit /b 0
    )
)

echo [WARN] Failed to install package via winget: %*
echo [WARN] Continue with already installed software or install packages manually.
exit /b 1

:ensure_java_home
if defined JAVA_HOME if exist "%JAVA_HOME%" (
    echo [OK] JAVA_HOME already set: %JAVA_HOME%
    exit /b 0
)

set "JDK_DIR="
for /d %%D in ("C:\Program Files\Microsoft\jdk-17*") do (
    set "JDK_DIR=%%~fD"
    goto :jdk_found
)
for /d %%D in ("C:\Program Files\Eclipse Adoptium\jdk-17*") do (
    set "JDK_DIR=%%~fD"
    goto :jdk_found
)
echo [WARN] JAVA_HOME not found automatically. Set it manually after JDK install.
exit /b 0

:jdk_found
setx JAVA_HOME "%JDK_DIR%" >nul
set "JAVA_HOME=%JDK_DIR%"
echo [OK] JAVA_HOME set: %JDK_DIR%
exit /b 0

:ensure_vosk_model
set "MODELS_DIR=%SERVER_DIR%\models"
set "MODEL_DIR=%MODELS_DIR%\vosk-model-small-ru-0.22"
set "ZIP_PATH=%MODELS_DIR%\vosk-model-small-ru-0.22.zip"
set "VOSK_URL=https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"

if not exist "%MODELS_DIR%" mkdir "%MODELS_DIR%"
if exist "%MODEL_DIR%" (
    echo [OK] Vosk model exists: %MODEL_DIR%
    exit /b 0
)

if not exist "%ZIP_PATH%" (
    echo [INFO] Downloading Vosk model...
    powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -Uri '%VOSK_URL%' -OutFile '%ZIP_PATH%'"
    if not "%ERRORLEVEL%"=="0" exit /b 1
    echo [OK] Downloaded archive: %ZIP_PATH%
)

echo [INFO] Extracting Vosk model...
powershell -NoProfile -ExecutionPolicy Bypass -Command "Expand-Archive -Path '%ZIP_PATH%' -DestinationPath '%MODELS_DIR%' -Force"
if not "%ERRORLEVEL%"=="0" exit /b 1

if exist "%MODEL_DIR%" (
    echo [OK] Vosk model ready: %MODEL_DIR%
    exit /b 0
)

echo [ERROR] Failed to extract Vosk model
exit /b 1

:step
echo.
echo ==^> %~1
exit /b 0

:fail
set "EXIT_CODE=%ERRORLEVEL%"
if "%EXIT_CODE%"=="0" set "EXIT_CODE=1"
if exist "%LOCK_FILE%" del /f /q "%LOCK_FILE%" >nul 2>nul
echo.
echo [ERROR] Installation finished with code %EXIT_CODE%.
pause
exit /b %EXIT_CODE%
