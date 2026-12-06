@echo off
chcp 65001 >nul
title Phone web remote
cd /d "%~dp0"
rem Lets another phone see and control the phone in a browser (this PC relays; needs Node.js)
where node >/dev/null 2>&1 || (echo Node.js not found. Install the LTS version from https://nodejs.org first. & pause & exit /b 1)
if not exist "%~dp0ws-scrcpy\dist\index.js" (echo ws-scrcpy is not built yet: run setup-ws-scrcpy.bat once. & pause & exit /b 1)
"%~dp0scrcpy-win64-v5.0.1\adb.exe" start-server >/dev/null 2>&1
node "%~dp0web-gateway.js"
pause
