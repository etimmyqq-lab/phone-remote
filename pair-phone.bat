@echo off
chcp 65001 >nul
set "PATH=%~dp0scrcpy-win64-v5.0.1;%PATH%"
echo ==== First-time pairing (only once) ====
echo Phone: Settings ^> Developer options ^> Wireless debugging ^> Pair device with pairing code
echo.
set /p PAIR=Enter the "IP address and port" shown in the pairing dialog (e.g. 192.168.1.23:37000): 
set /p CODE=Enter the 6-digit pairing code: 
adb pair %PAIR% %CODE% || goto fail
echo.
echo Back on the main "Wireless debugging" screen, look at the "IP address and port" at the top (different from the one above)
set /p CONN=Enter that IP address and port: 
adb connect %CONN% || goto fail
for /f "tokens=1 delims=:" %%i in ("%CONN%") do set IP=%%i
echo %IP%>"%~dp0phone-ip.txt"
if exist "%~dp0autoadb.apk" (
  echo Installing the AutoADB app ^(turns wireless debugging on after every reboot^)...
  adb -s %CONN% install -r "%~dp0autoadb.apk"
  adb -s %CONN% shell pm grant tw.mix.autoadb android.permission.WRITE_SECURE_SETTINGS
  adb -s %CONN% shell dumpsys deviceidle whitelist +tw.mix.autoadb
  adb -s %CONN% shell am broadcast -n tw.mix.autoadb/.BootReceiver
  echo On the phone: open AutoADB and type your home Wi-Fi name, so it can press "Allow" for you after a reboot.
)
echo.
echo Done! From now on just double-click connect-phone.bat
pause
exit /b
:fail
echo Failed: make sure both are on the same Wi-Fi and the pairing code has not expired, then try again.
pause
