@echo off
setlocal
cd /d "%~dp0"

echo ============================================
echo   AbhyasMitra AI - Backend Server
echo ============================================

if not exist ".env" (
    if exist ".env.example" (
        copy ".env.example" ".env" >nul
        echo [!] Created backend\.env from .env.example.
        echo [!] Open backend\.env and paste your GEMINI_API_KEY before using the app.
    )
)

if not exist ".venv\Scripts\python.exe" (
    where python >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Python is not installed or not on PATH.
        echo Install Python 3.10 or 3.11 ^(64-bit^) and tick "Add python.exe to PATH".
        pause
        exit /b 1
    )
    echo [*] Creating Python virtual environment...
    python -m venv .venv
    if errorlevel 1 (
        echo [ERROR] Failed to create .venv
        pause
        exit /b 1
    )
    echo [*] Installing backend requirements ^(this takes 2-5 minutes on first run^)...
    ".venv\Scripts\python.exe" -m pip install --upgrade pip
    ".venv\Scripts\python.exe" -m pip install -r requirements.txt
    if errorlevel 1 (
        echo [ERROR] Failed to install requirements.
        pause
        exit /b 1
    )
)

powershell -NoProfile -Command "try { $r = Invoke-RestMethod -Uri 'http://127.0.0.1:5000/api/v1/health' -TimeoutSec 2; if ($r.status -eq 'ok') { exit 0 } else { exit 1 } } catch { exit 1 }"
if not errorlevel 1 (
    echo [OK] Backend server is already running at http://127.0.0.1:5000
    echo      Health check: http://127.0.0.1:5000/api/v1/health
    pause
    exit /b 0
)

echo [*] Starting Flask server on http://127.0.0.1:5000 ...
echo [*] Keep this window open while using the Android app.
echo.
".venv\Scripts\python.exe" run.py
if errorlevel 1 (
    echo.
    echo [ERROR] Server stopped with an error.
    pause
)
