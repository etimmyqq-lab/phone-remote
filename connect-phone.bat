@echo off
chcp 65001 >nul
setlocal DisableDelayedExpansion
set "PATH=%~dp0scrcpy-win64-v5.0.1;%PATH%"

rem Read preferred IP (used to pick the right phone when multiple devices exist)
set "PREF_IP="
if exist "%~dp0phone-ip.txt" (
  for /f "usebackq tokens=1" %%I in ("%~dp0phone-ip.txt") do (
    if not defined PREF_IP (
      set "RAW_IP=%%I"
      call :is_ip RAW_IP && set "PREF_IP=%%I"
    )
  )
)

echo Searching for phone...

rem (a) Check adb devices for an already-connected wireless device
call :scan_devices
if defined SERIAL (
  call :prefer_online_by_mdns
  goto launch
)

rem Disconnect any offline wireless entries before reconnecting
if defined OFFLINE_LIST call :drop_offline

rem (b) Discover via adb mdns services (_adb-tls-connect._tcp)
call :scan_mdns
if not defined CAND_ADDRS (
  rem Wait briefly and retry once if the adb daemon just started
  timeout /t 2 /nobreak >nul
  call :scan_devices
  if defined SERIAL (
    call :prefer_online_by_mdns
    goto launch
  )
  if defined OFFLINE_LIST call :drop_offline
  call :scan_mdns
)

if not defined CAND_ADDRS goto notfound

rem (c) Try candidates in order (phone-ip.txt matches are listed first)
for %%A in (%CAND_ADDRS%) do (
  set "TRY_ADDR=%%A"
  call :try_connect TRY_ADDR
  if defined SERIAL goto launch
)

goto connect_fail

:launch
call :is_serial SERIAL || goto notfound
echo Connected to %SERIAL%, opening phone screen...
rem --no-audio keeps audio on the phone; -w stays awake while plugged in
start "" scrcpy.exe -s %SERIAL% --no-audio -w --window-title=Phone
timeout /t 5 >nul
tasklist /fi "imagename eq scrcpy.exe" | find /i "scrcpy.exe" >nul || (
  echo Could not open phone screen: %SERIAL% -- make sure the phone is unlocked and Wireless debugging is on.
  pause
)
exit /b 0

:notfound
echo Phone not found -- make sure phone and PC are on the same Wi-Fi and Wireless debugging is on.
echo If you have not paired yet, run pair-phone.bat first.
pause
exit /b 1

:connect_fail
echo Phone found, but could not connect -- make sure this PC is paired with the phone, or run pair-phone.bat again.
pause
exit /b 1

rem === Scan adb devices for wireless entries (device / offline) ===
:scan_devices
set "SERIAL="
set "FIRST_ONLINE="
set "PREF_ONLINE="
set "ONLINE_LIST="
set "OFFLINE_LIST="
set /a ONLINE_CNT=0
for /f "tokens=1,2" %%A in ('adb devices 2^>nul') do (
  set "RAW_SER=%%A"
  set "RAW_ST=%%B"
  call :handle_device_row
)
if defined PREF_ONLINE (
  set "SERIAL=%PREF_ONLINE%"
) else if defined FIRST_ONLINE (
  set "SERIAL=%FIRST_ONLINE%"
)
exit /b 0

:handle_device_row
setlocal EnableDelayedExpansion
if /i "!RAW_ST!"=="device" (
  call :is_wireless_serial RAW_SER || (endlocal & exit /b 0)
  set "V_FIRST=!FIRST_ONLINE!"
  if not defined V_FIRST set "V_FIRST=!RAW_SER!"
  set "V_PREF=!PREF_ONLINE!"
  if not defined V_PREF if defined PREF_IP (
    call :is_addr RAW_SER && (
      for /f "tokens=1 delims=:" %%H in ("!RAW_SER!") do (
        if "%%H"=="!PREF_IP!" set "V_PREF=!RAW_SER!"
      )
    )
  )
  if defined ONLINE_LIST (set "V_LIST=!ONLINE_LIST! !RAW_SER!") else (set "V_LIST=!RAW_SER!")
  set /a V_CNT=ONLINE_CNT+1
  if not defined V_PREF set "V_PREF=-"
  for /f "tokens=1,2,3* delims=|" %%F in ("!V_FIRST!|!V_PREF!|!V_CNT!|!V_LIST!") do (
    endlocal
    set "FIRST_ONLINE=%%F"
    if not "%%G"=="-" set "PREF_ONLINE=%%G"
    set "ONLINE_CNT=%%H"
    set "ONLINE_LIST=%%I"
  )
  exit /b 0
)
if /i "!RAW_ST!"=="offline" (
  call :is_wireless_serial RAW_SER || (endlocal & exit /b 0)
  if defined OFFLINE_LIST (set "V_OFF=!OFFLINE_LIST! !RAW_SER!") else (set "V_OFF=!RAW_SER!")
  for /f "delims=" %%O in ("!V_OFF!") do (
    endlocal
    set "OFFLINE_LIST=%%O"
  )
  exit /b 0
)
endlocal & exit /b 0

rem === When multiple online devices exist without an IP match, resolve via mDNS ===
:prefer_online_by_mdns
if not defined PREF_IP exit /b 0
if defined PREF_ONLINE exit /b 0
if %ONLINE_CNT% LEQ 1 exit /b 0
for /f "tokens=1,2,3" %%A in ('adb mdns services 2^>nul') do (
  set "M_NAME=%%A"
  set "M_SVC=%%B"
  set "M_ADDR=%%C"
  call :match_pref_online_mdns
)
exit /b 0

:match_pref_online_mdns
setlocal EnableDelayedExpansion
set "OK_SVC="
if /i "!M_SVC!"=="_adb-tls-connect._tcp" set "OK_SVC=1"
if /i "!M_SVC!"=="_adb-tls-connect._tcp." set "OK_SVC=1"
if not defined OK_SVC endlocal & exit /b 0
call :is_serial M_NAME || (endlocal & exit /b 0)
call :is_addr M_ADDR || (endlocal & exit /b 0)
for /f "tokens=1 delims=:" %%H in ("!M_ADDR!") do set "M_IP=%%H"
if not "!M_IP!"=="!PREF_IP!" endlocal & exit /b 0
for %%S in (!ONLINE_LIST!) do (
  set "CHK_S=%%S"
  if /i "!CHK_S!"=="!M_NAME!._adb-tls-connect._tcp" (
    for /f "delims=" %%R in ("!CHK_S!") do (
      endlocal & set "SERIAL=%%R" & set "PREF_ONLINE=%%R" & exit /b 0
    )
  )
  if /i "!CHK_S!"=="!M_NAME!._adb-tls-connect._tcp." (
    for /f "delims=" %%R in ("!CHK_S!") do (
      endlocal & set "SERIAL=%%R" & set "PREF_ONLINE=%%R" & exit /b 0
    )
  )
)
endlocal & exit /b 0

rem === Disconnect all offline wireless entries ===
:drop_offline
set "HAD_MDNS="
for %%S in (%OFFLINE_LIST%) do (
  set "D_SER=%%S"
  call :is_serial D_SER && (
    call :is_addr D_SER || set "HAD_MDNS=1"
    adb disconnect %%S >nul 2>&1
  )
)
if defined HAD_MDNS adb reconnect offline >nul 2>&1
exit /b 0

rem === Scan adb mdns services for _adb-tls-connect._tcp ===
:scan_mdns
set "PREF_ADDRS="
set "OTHER_ADDRS="
set "CAND_ADDRS="
for /f "tokens=1,2,3" %%A in ('adb mdns services 2^>nul') do (
  set "M_SVC=%%B"
  set "M_ADDR=%%C"
  call :handle_mdns_row
)
if defined PREF_ADDRS (
  if defined OTHER_ADDRS (
    set "CAND_ADDRS=%PREF_ADDRS% %OTHER_ADDRS%"
  ) else (
    set "CAND_ADDRS=%PREF_ADDRS%"
  )
) else (
  set "CAND_ADDRS=%OTHER_ADDRS%"
)
exit /b 0

:handle_mdns_row
setlocal EnableDelayedExpansion
set "OK_SVC="
if /i "!M_SVC!"=="_adb-tls-connect._tcp" set "OK_SVC=1"
if /i "!M_SVC!"=="_adb-tls-connect._tcp." set "OK_SVC=1"
if not defined OK_SVC endlocal & exit /b 0
call :is_addr M_ADDR || (endlocal & exit /b 0)
for %%E in (!PREF_ADDRS! !OTHER_ADDRS!) do if "%%E"=="!M_ADDR!" endlocal & exit /b 0
set "M_IP="
for /f "tokens=1 delims=:" %%H in ("!M_ADDR!") do set "M_IP=%%H"
if defined PREF_IP if "!M_IP!"=="!PREF_IP!" (
  set "V=!PREF_ADDRS!"
  if defined V (set "V=!V! !M_ADDR!") else (set "V=!M_ADDR!")
  for /f "delims=" %%R in ("!V!") do (endlocal & set "PREF_ADDRS=%%R" & exit /b 0)
)
set "V=!OTHER_ADDRS!"
if defined V (set "V=!V! !M_ADDR!") else (set "V=!M_ADDR!")
for /f "delims=" %%R in ("!V!") do (endlocal & set "OTHER_ADDRS=%%R" & exit /b 0)

rem === Connect to one IP:port candidate (disconnect and retry once if offline) ===
:try_connect
setlocal EnableDelayedExpansion
set "ADDR=!%~1!"
call :is_addr ADDR || (endlocal & exit /b 1)
echo Connecting to !ADDR! ...
adb connect !ADDR!
endlocal
call :scan_devices
if not defined SERIAL if defined OFFLINE_LIST (
  call :drop_offline
  setlocal EnableDelayedExpansion
  set "ADDR=!%~1!"
  adb connect !ADDR!
  endlocal
  call :scan_devices
)
exit /b 0

rem === Validation helpers ===
:is_wireless_serial
call :is_addr %~1 && exit /b 0
call :is_mdns_serial %~1 && exit /b 0
exit /b 1

:is_mdns_serial
setlocal EnableDelayedExpansion
set "S=!%~1!"
call :is_serial S || (endlocal & exit /b 1)
if not "!S:~22,1!"=="" if /i "!S:~-22!"=="._adb-tls-connect._tcp" endlocal & exit /b 0
if not "!S:~23,1!"=="" if /i "!S:~-23!"=="._adb-tls-connect._tcp." endlocal & exit /b 0
if not "!S:~10,1!"=="" if /i "!S:~-10!"=="._adb._tcp" endlocal & exit /b 0
if not "!S:~11,1!"=="" if /i "!S:~-11!"=="._adb._tcp." endlocal & exit /b 0
endlocal & exit /b 1

:is_serial
setlocal EnableDelayedExpansion
set "S=!%~1!"
if not defined S endlocal & exit /b 1
set "C=!S!"
for %%K in (a b c d e f g h i j k l m n o p q r s t u v w x y z 0 1 2 3 4 5 6 7 8 9 . _ : -) do if defined C set "C=!C:%%K=!"
if defined C endlocal & exit /b 1
endlocal & exit /b 0

:is_addr
setlocal EnableDelayedExpansion
set "S=!%~1!"
if not defined S endlocal & exit /b 1
call :is_serial S || (endlocal & exit /b 1)
set "HOST="
set "PORT="
set "EXTRA="
for /f "tokens=1,2,3 delims=:" %%A in ("!S!") do (
  set "HOST=%%A"
  set "PORT=%%B"
  set "EXTRA=%%C"
)
if defined EXTRA endlocal & exit /b 1
if not defined HOST endlocal & exit /b 1
if not defined PORT endlocal & exit /b 1
if not "!S!"=="!HOST!:!PORT!" endlocal & exit /b 1
call :is_ip HOST || (endlocal & exit /b 1)
set "PC=!PORT!"
for %%K in (0 1 2 3 4 5 6 7 8 9) do if defined PC set "PC=!PC:%%K=!"
if defined PC endlocal & exit /b 1
if "!PORT:~0,1!"=="0" endlocal & exit /b 1
if not "!PORT:~5,1!"=="" endlocal & exit /b 1
set /a "PN=PORT" 2>nul
if !PN! LSS 1 endlocal & exit /b 1
if !PN! GTR 65535 endlocal & exit /b 1
endlocal & exit /b 0

:is_ip
setlocal EnableDelayedExpansion
set "S=!%~1!"
if not defined S endlocal & exit /b 1
set "C=!S!"
for %%K in (0 1 2 3 4 5 6 7 8 9 .) do if defined C set "C=!C:%%K=!"
if defined C endlocal & exit /b 1
set "O1=" & set "O2=" & set "O3=" & set "O4=" & set "O5="
for /f "tokens=1-5 delims=." %%A in ("!S!") do (
  set "O1=%%A" & set "O2=%%B" & set "O3=%%C" & set "O4=%%D" & set "O5=%%E"
)
if defined O5 endlocal & exit /b 1
if not defined O4 endlocal & exit /b 1
if not "!S!"=="!O1!.!O2!.!O3!.!O4!" endlocal & exit /b 1
for %%O in (!O1! !O2! !O3! !O4!) do (
  set "OC=%%O"
  if not "!OC:~3,1!"=="" endlocal & exit /b 1
  if not "!OC:~1,1!"=="" if "!OC:~0,1!"=="0" endlocal & exit /b 1
  set /a "ON=%%O" 2>nul
  if !ON! LSS 0 endlocal & exit /b 1
  if !ON! GTR 255 endlocal & exit /b 1
)
endlocal & exit /b 0
