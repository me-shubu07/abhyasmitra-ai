param(
    [int]$Port = 5000,
    [int]$WaitSeconds = 15
)

$ErrorActionPreference = "Stop"
$backendDir = $PSScriptRoot
$healthUrl = "http://127.0.0.1:$Port/api/v1/health"

function Test-BackendHealth {
    try {
        $resp = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2
        return ($resp -and $resp.status -eq "ok")
    } catch {
        return $false
    }
}

function Enable-AdbReverseForPhones {
    $adb = $null
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) {
        $adb = $cmd.Source
    } elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") {
        $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
    }
    if (-not $adb) { return }

    try {
        $lines = & $adb devices 2>$null
        foreach ($line in $lines) {
            if ($line -match '^(\S+)\s+device\s*$') {
                $serial = $matches[1]
                if ($serial -notlike "emulator-*") {
                    & $adb -s $serial reverse "tcp:$Port" "tcp:$Port" 2>$null | Out-Null
                    if ($LASTEXITCODE -eq 0) {
                        Write-Host "[Backend] USB phone '$serial' linked via adb reverse (use http://127.0.0.1:$Port/)"
                    }
                }
            }
        }
    } catch {
        # Best-effort only
    }
}

Enable-AdbReverseForPhones

$lanIps = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.254.*" } |
    Select-Object -ExpandProperty IPAddress
if ($lanIps) {
    $urls = ($lanIps | ForEach-Object { "http://${_}:$Port/" }) -join ", "
    Write-Host "[Backend] Wi-Fi / LAN URL(s): $urls"
}

if (Test-BackendHealth) {
    Write-Host "[Backend] Already running at http://127.0.0.1:$Port"
    exit 0
}

$pythonExe = Join-Path $backendDir ".venv\Scripts\python.exe"
$runPy = Join-Path $backendDir "run.py"

if (-not (Test-Path $pythonExe)) {
    Write-Host "[Backend] First-time setup needed (no .venv found). Opening start_backend.bat..."
    $bat = Join-Path $backendDir "start_backend.bat"
    Start-Process -FilePath "cmd.exe" -ArgumentList "/c", "`"$bat`"" -WorkingDirectory $backendDir
} else {
    Write-Host "[Backend] Starting Flask server in a separate window..."
    # Start cmd /k in a new window so it stays independent of Gradle / VS Code / parent shell
    $cmdLine = "title AbhyasMitra Backend Server && `"$pythonExe`" `"$runPy`""
    Start-Process -FilePath "cmd.exe" -ArgumentList "/k", $cmdLine -WorkingDirectory $backendDir -WindowStyle Minimized
}

$deadline = (Get-Date).AddSeconds($WaitSeconds)
while ((Get-Date) -lt $deadline) {
    if (Test-BackendHealth) {
        Write-Host "[Backend] Server is UP at http://127.0.0.1:$Port"
        exit 0
    }
    Start-Sleep -Milliseconds 500
}

Write-Host "[Backend] Server is still starting in the background window (check 'AbhyasMitra Backend Server')."
exit 0
