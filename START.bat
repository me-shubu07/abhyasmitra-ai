@echo off
setlocal
cd /d "%~dp0"

echo ============================================
echo   AbhyasMitra AI - Start Server + Android App
echo ============================================
echo.

echo [1/3] Starting Backend Server...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0backend\ensure_backend.ps1"

echo.
echo [2/3] Checking Android Emulator / Phone...
set "ADB_CMD=adb"
where adb >nul 2>&1
if errorlevel 1 (
    if exist "%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" (
        set "ADB_CMD=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
    ) else (
        echo [ERROR] adb not found. Open the 'android' folder in Android Studio and click Run.
        pause
        exit /b 1
    )
)

set "HAS_DEVICE="
for /f "tokens=1,2" %%a in ('"%ADB_CMD%" devices') do (
    if "%%b"=="device" set "HAS_DEVICE=1"
)

if not defined HAS_DEVICE (
    set "EMULATOR_EXE=%LOCALAPPDATA%\Android\Sdk\emulator\emulator.exe"
    if exist "%EMULATOR_EXE%" (
        for /f "delims=" %%v in ('"%EMULATOR_EXE%" -list-avds') do (
            set "FIRST_AVD=%%v"
            goto :launch_avd
        )
    )
    echo [ERROR] No Android phone or emulator connected.
    echo Please start an emulator in Android Studio ^(or plug in your phone with USB debugging^), then run START.bat again.
    pause
    exit /b 1
)

:launch_avd
if not defined HAS_DEVICE if defined FIRST_AVD (
    echo [*] Launching Android emulator: %FIRST_AVD% ...
    start "Android Emulator" "%EMULATOR_EXE%" -avd "%FIRST_AVD%"
    echo [*] Waiting for emulator to boot...
    "%ADB_CMD%" wait-for-device
    :wait_boot
    for /f "delims=" %%s in ('"%ADB_CMD%" shell getprop sys.boot_completed 2^>nul') do set "BOOTED=%%s"
    if not "%BOOTED%"=="1" (
        timeout /t 2 /nobreak >nul
        goto :wait_boot
    )
)

echo.
echo [3/3] Building, installing, and launching Android app...
pushd "%~dp0android"
call gradlew.bat :app:assembleDebug
if errorlevel 1 (
    popd
    echo [ERROR] Android build failed.
    pause
    exit /b 1
)
popd

"%ADB_CMD%" install -r "%~dp0android\app\build\outputs\apk\debug\app-debug.apk"
if errorlevel 1 (
    echo [ERROR] Failed to install APK.
    pause
    exit /b 1
)

"%ADB_CMD%" shell am start -n com.abhyasmitra.ai/.MainActivity
echo.
echo [DONE] Backend server is running and AbhyasMitra AI is open on your device!
echo        Backend URL for emulator: http://10.0.2.2:5000/
pause
