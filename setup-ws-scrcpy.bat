@echo off
chcp 65001 >nul
cd /d "%~dp0"
rem One-time: download ws-scrcpy, apply our safety patch, build it. Needs Git and Node.js.
where git >/dev/null 2>&1 || (echo Git not found: install it from https://git-scm.com & pause & exit /b 1)
where node >/dev/null 2>&1 || (echo Node.js not found: install the LTS version from https://nodejs.org & pause & exit /b 1)
if not exist ws-scrcpy git clone https://github.com/NetrisTV/ws-scrcpy.git ws-scrcpy || goto fail
cd ws-scrcpy
git checkout cd6cea6ebde17af6685c2b325183fc24bef9d52b || goto fail
git apply --ignore-whitespace ..\ws-scrcpy.patch || goto fail
call npm install --ignore-scripts --no-audit --no-fund || goto fail
call npm run dist || goto fail
cd dist
call npm install --ignore-scripts --no-audit --no-fund --omit=dev || goto fail
echo.
echo Done. Now double-click web-remote.bat
pause
exit /b
:fail
echo Setup failed, see the messages above.
pause
