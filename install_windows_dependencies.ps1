param(
    [switch]$InstallAndroidStudio,
    [switch]$BuildAndroid
)

$ErrorActionPreference = "Stop"

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Ok([string]$Message) {
    Write-Host "[OK] $Message" -ForegroundColor Green
}

function Write-WarnMsg([string]$Message) {
    Write-Host "[WARN] $Message" -ForegroundColor Yellow
}

function Write-Info([string]$Message) {
    Write-Host "[INFO] $Message" -ForegroundColor Gray
}

function Has-Command([string]$Name) {
    return $null -ne (Get-Command $Name -ErrorAction SilentlyContinue)
}

function Install-WingetPackage([string[]]$Ids) {
    if (-not (Has-Command "winget")) {
        Write-WarnMsg "winget not found. Install system dependencies manually."
        return
    }

    foreach ($id in $Ids) {
        try {
            $installed = winget list --id $id --exact 2>$null
            if ($LASTEXITCODE -eq 0 -and $installed) {
                Write-Ok "Already installed: $id"
                return
            }
        } catch {
            # continue
        }
    }

    foreach ($id in $Ids) {
        Write-Info "Trying to install: $id"
        winget install --id $id --exact --accept-source-agreements --accept-package-agreements --silent
        if ($LASTEXITCODE -eq 0) {
            Write-Ok "Installed: $id"
            return
        }
    }

    throw "Failed to install package via winget: $($Ids -join ', ')"
}

function Resolve-Python311() {
    if (Has-Command "py") {
        & py -3.11 -c "import sys; print(sys.executable)" 2>$null
        if ($LASTEXITCODE -eq 0) {
            return "py -3.11"
        }
    }

    if (Has-Command "python") {
        $ver = & python -c "import sys; print(f'{sys.version_info.major}.{sys.version_info.minor}')" 2>$null
        if ($LASTEXITCODE -eq 0 -and $ver -eq "3.11") {
            return "python"
        }
    }

    return $null
}

function Ensure-JavaHome() {
    if ($env:JAVA_HOME -and (Test-Path $env:JAVA_HOME)) {
        Write-Ok "JAVA_HOME already set: $env:JAVA_HOME"
        return
    }

    $candidates = @()
    $candidates += Get-ChildItem "C:\Program Files\Microsoft" -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -like "jdk-17*" } | ForEach-Object { $_.FullName }
    $candidates += Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -like "jdk-17*" } | ForEach-Object { $_.FullName }

    $jdk = $candidates | Select-Object -First 1
    if ($jdk) {
        [Environment]::SetEnvironmentVariable("JAVA_HOME", $jdk, "User")
        $env:JAVA_HOME = $jdk
        Write-Ok "JAVA_HOME set: $jdk"
    } else {
        Write-WarnMsg "JAVA_HOME not found automatically. Set it manually after JDK install."
    }
}

function Ensure-AndroidLocalProperties([string]$AndroidDir) {
    $sdkPath = $env:ANDROID_SDK_ROOT
    if (-not $sdkPath) { $sdkPath = $env:ANDROID_HOME }
    if (-not $sdkPath) { $sdkPath = Join-Path $env:LOCALAPPDATA "Android\Sdk" }

    if (-not (Test-Path $sdkPath)) {
        Write-WarnMsg "Android SDK not found at: $sdkPath"
        Write-WarnMsg "Open Android Studio -> SDK Manager, install SDK, then run this script again."
        return
    }

    $escaped = $sdkPath -replace "\\", "\\\\"
    $localProps = Join-Path $AndroidDir "local.properties"
    Set-Content -Path $localProps -Value "sdk.dir=$escaped" -Encoding ASCII
    Write-Ok "Updated local.properties: $localProps"
}

function Ensure-VoskModel([string]$ServerDir) {
    $modelsDir = Join-Path $ServerDir "models"
    $modelDir = Join-Path $modelsDir "vosk-model-small-ru-0.22"
    $zipPath = Join-Path $modelsDir "vosk-model-small-ru-0.22.zip"
    $url = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"

    New-Item -ItemType Directory -Path $modelsDir -Force | Out-Null

    if (Test-Path $modelDir) {
        Write-Ok "Vosk model exists: $modelDir"
        return
    }

    if (-not (Test-Path $zipPath)) {
        Write-Info "Downloading Vosk model..."
        Invoke-WebRequest -Uri $url -OutFile $zipPath
        Write-Ok "Downloaded archive: $zipPath"
    }

    Write-Info "Extracting Vosk model..."
    Expand-Archive -Path $zipPath -DestinationPath $modelsDir -Force
    if (Test-Path $modelDir) {
        Write-Ok "Vosk model ready: $modelDir"
    } else {
        throw "Failed to extract Vosk model"
    }
}

$RootDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$AndroidDir = Join-Path $RootDir "Android"
$ServerDir = Join-Path $RootDir "SERVER"
$Requirements = Join-Path $ServerDir "requirements.txt"
$VenvDir = Join-Path $ServerDir ".venv"
$VenvPython = Join-Path $VenvDir "Scripts\python.exe"

Write-Step "Checking project structure"
if (-not (Test-Path $AndroidDir)) { throw "Android folder not found: $AndroidDir" }
if (-not (Test-Path $ServerDir)) { throw "SERVER folder not found: $ServerDir" }
if (-not (Test-Path $Requirements)) { throw "requirements.txt not found: $Requirements" }
Write-Ok "Project structure is valid"

Write-Step "Installing system dependencies (winget)"
Install-WingetPackage -Ids @("Python.Python.3.11")
Install-WingetPackage -Ids @("Microsoft.OpenJDK.17", "EclipseAdoptium.Temurin.17.JDK")
Install-WingetPackage -Ids @("Microsoft.VCRedist.2015+.x64")
if ($InstallAndroidStudio) {
    Install-WingetPackage -Ids @("Google.AndroidStudio")
}

Write-Step "Checking Python 3.11"
$pythonCmd = Resolve-Python311
if (-not $pythonCmd) {
    throw "Python 3.11 not found in PATH. Restart terminal and run script again."
}
Write-Ok "Python command: $pythonCmd"

Write-Step "Creating venv and installing Python server dependencies"
if (-not (Test-Path $VenvDir)) {
    if ($pythonCmd -eq "py -3.11") {
        & py -3.11 -m venv $VenvDir
    } else {
        & python -m venv $VenvDir
    }
    Write-Ok "Created venv: $VenvDir"
} else {
    Write-Ok "Venv already exists: $VenvDir"
}

& $VenvPython -m pip install --upgrade pip setuptools wheel
& $VenvPython -m pip install -r $Requirements
Write-Ok "Python dependencies installed"

Write-Step "Validating Python imports"
& $VenvPython -c "import av, cv2, numpy, aiohttp, aiortc, cryptography, ultralytics, vosk; print('imports-ok')"
Write-Ok "Python imports validated"

Write-Step "Checking server model files"
Ensure-VoskModel -ServerDir $ServerDir

$requiredLocalFiles = @(
    (Join-Path $ServerDir "yolo26n-face.pt"),
    (Join-Path $ServerDir "facial_expression_recognition_mobilefacenet_2022july.onnx")
)
foreach ($f in $requiredLocalFiles) {
    if (Test-Path $f) {
        Write-Ok "Found: $f"
    } else {
        Write-WarnMsg "Missing: $f"
    }
}

$llamaExeA = Join-Path $ServerDir "models\llama-b8322-bin-win-cpu-x64\llama-server.exe"
$llamaExeB = Join-Path $ServerDir "models\llama-server.exe"
if ((Test-Path $llamaExeA) -or (Test-Path $llamaExeB)) {
    Write-Ok "llama-server.exe found"
} else {
    Write-WarnMsg "llama-server.exe not found (required for local LLM)"
}

$gguf = Get-ChildItem -Path (Join-Path $ServerDir "models") -Recurse -File -Filter *.gguf -ErrorAction SilentlyContinue | Select-Object -First 1
if ($gguf) {
    Write-Ok "GGUF model found: $($gguf.FullName)"
} else {
    Write-WarnMsg "GGUF model not found (required for local LLM)"
}

Write-Step "Configuring Android toolchain"
Ensure-JavaHome
Ensure-AndroidLocalProperties -AndroidDir $AndroidDir

if ($BuildAndroid) {
    Write-Step "Building Android Debug APK"
    Push-Location $AndroidDir
    try {
        & .\gradlew.bat :app:assembleDebug
    } finally {
        Pop-Location
    }
    Write-Ok "Android build finished"
}

Write-Step "Done"
Write-Host ("1) Start servers: {0}\start_all_servers.bat" -f $RootDir)
Write-Host ("2) Open Android project in Android Studio: {0}" -f $AndroidDir)
Write-Host ("3) If you used -BuildAndroid, APK: {0}\app\build\outputs\apk\debug\app-debug.apk" -f $AndroidDir)
