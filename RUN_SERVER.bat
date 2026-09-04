@echo off
chcp 65001 > nul
title Baby Monitor - Signaling Server Runner
color 0A

echo ======================================================================
echo                  BABY MONITOR - SIGNALING SERVER                      
echo ======================================================================
echo.

cd /d "%~dp0server"

for /f "tokens=*" %%i in ('powershell -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.*' } | Select-Object -ExpandProperty IPAddress | Select-Object -First 1"') do set LOCAL_IP=%%i

if "%LOCAL_IP%"=="" set LOCAL_IP=127.0.0.1

echo [SERVER INFO]
echo  - LAN IP:    http://%LOCAL_IP%:8080
echo  - WebSocket: ws://%LOCAL_IP%:8080/ws
echo.
echo Starting Signaling Server...
echo.

npm start
pause
