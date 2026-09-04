# Baby Monitor - All-in-One Launcher PowerShell Script
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$Host.UI.RawUI.WindowTitle = "Baby Monitor - All-in-One Launcher"

Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host "          BABY MONITOR - TWO-PHONE CAMERA MONITORING SYSTEM            " -ForegroundColor Cyan
Write-Host "======================================================================" -ForegroundColor Cyan
Write-Host ""

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$adbPath = "C:\Users\HJ\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$apkPath = "$scriptDir\android\app\build\outputs\apk\debug\app-debug.apk"
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"

# 1. Get Local IP Address
$localIp = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { 
    $_.IPAddress -like "192.168.*" -or $_.IPAddress -like "10.*" 
} | Select-Object -ExpandProperty IPAddress | Select-Object -First 1)

if (-not $localIp) {
    $localIp = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { 
        $_.IPAddress -notlike "127.*" -and $_.IPAddress -notlike "169.*" 
    } | Select-Object -ExpandProperty IPAddress | Select-Object -First 1)
}

if (-not $localIp) { $localIp = "127.0.0.1" }

Write-Host "[THONG TIN MANG NOI BO]" -ForegroundColor Yellow
Write-Host "  - Dia chi IP may tinh:  $localIp" -ForegroundColor White
Write-Host "  - Duong dan HTTP:       http://${localIp}:8080" -ForegroundColor White
Write-Host "  - Duong dan WebSocket:  ws://${localIp}:8080/ws" -ForegroundColor White
Write-Host ""
Write-Host "----------------------------------------------------------------------" -ForegroundColor DarkGray

# 2. Start Signaling Server
Write-Host "[1/4] Dang khoi dong Signaling Server..." -ForegroundColor Cyan
Start-Process cmd -ArgumentList "/k cd /d `"$scriptDir\server`" && title BabyMonitor Signaling Server && npm start"
Start-Sleep -Seconds 2

try {
    $res = Invoke-RestMethod -Uri "http://localhost:8080/health" -TimeoutSec 3
    Write-Host "[THANH CONG] Signaling Server da hoat dong! (Status: $($res.status))" -ForegroundColor Green
} catch {
    Write-Host "[CANH BAO] Dang cho Signaling Server san sang..." -ForegroundColor Yellow
}

# 3. Check or Build APK
Write-Host ""
if (-not (Test-Path $apkPath)) {
    Write-Host "[2/4] Dang bien dich file APK (gradlew assembleDebug)..." -ForegroundColor Cyan
    Push-Location "$scriptDir\android"
    & ".\gradlew.bat" assembleDebug
    Pop-Location
} else {
    Write-Host "[2/4] File APK da san sang: $apkPath" -ForegroundColor Green
}

# 4. Check and Install/Launch on Connected Phones
Write-Host ""
Write-Host "[3/4] Dang tim thiet bi Android ket noi qua ADB..." -ForegroundColor Cyan
if (Test-Path $adbPath) {
    $rawList = & $adbPath devices
    $deviceList = @($rawList | Where-Object { $_ -match "\s+device$" } | ForEach-Object { ($_ -split "\s+")[0].Trim() })
    
    if ($deviceList.Count -gt 0) {
        foreach ($dev in $deviceList) {
            Write-Host "  -> Tim thay thiet bi: $dev" -ForegroundColor Green
            Write-Host "  -> Dang cai dat APK len $dev..." -ForegroundColor Cyan
            & $adbPath -s $dev install -r $apkPath | Out-Null
            Write-Host "  -> Dang mo ung dung Baby Monitor tren $dev..." -ForegroundColor Cyan
            & $adbPath -s $dev shell am start -n com.babymonitor/.MainActivity | Out-Null
            Write-Host "  [THANH CONG] Ung dung da mo tren thiet bi $dev!" -ForegroundColor Green
        }
    } else {
        Write-Host "  [THONG BAO] Chua phat hien thiet bi cam qua USB/Wi-Fi." -ForegroundColor Yellow
        Write-Host "  (Ban co the mo Android Studio de chay may ao hoac cam dien thoai vao)." -ForegroundColor DarkGray
    }
}

# 5. Open Browser Health Check
Write-Host ""
Write-Host "[4/4] Dang mo trinh duyet kiem tra Server..." -ForegroundColor Cyan
Start-Process "http://localhost:8080/health"

Write-Host ""
Write-Host "======================================================================" -ForegroundColor Green
Write-Host "                 HE THONG DA SAN SANG HOAT DONG!                      " -ForegroundColor Green
Write-Host "======================================================================" -ForegroundColor Green
Write-Host "  - Server Signaling dang chay tai port 8080."
Write-Host "  - Ung dung da duoc cai dat va mo tren dien thoai."
Write-Host ""
Write-Host "Nhan phim bat ky de thoat trinh khoi chay..." -ForegroundColor Gray
$null = $Host.UI.RawUI.ReadKey("NoEcho,IncludeKeyDown")
