@echo off
setlocal enabledelayedexpansion
set ADB=C:\Users\user\platform-tools\adb.exe
set DIR=D:\android-dev\projects\restguard
set CFG=/data/data/com.family.restguard/shared_prefs/cfg.xml

set BOXIP=
if exist "%DIR%\device-ip.txt" set /p BOXIP=<"%DIR%\device-ip.txt"
if not defined BOXIP set BOXIP=192.168.0.118
set DEV=%BOXIP%:5555

ping -n 3 %BOXIP% >nul 2>&1
if errorlevel 1 goto :discover
goto :checkdev
:discover
powershell -NoProfile -ExecutionPolicy Bypass -File "%DIR%\find-box.ps1" >nul 2>&1
if not exist "%DIR%\device-ip.txt" goto :offline
set /p BOXIP=<"%DIR%\device-ip.txt"
set DEV=%BOXIP%:5555
ping -n 3 %BOXIP% >nul 2>&1
if errorlevel 1 goto :offline
:checkdev
"%ADB%" connect %DEV% >nul 2>&1
"%ADB%" devices > "%TEMP%\rg_dev3.txt" 2>&1
findstr /C:"%DEV%" "%TEMP%\rg_dev3.txt" | findstr /C:"device" >nul 2>&1
if errorlevel 1 goto :offline
goto :online
:offline
echo [%date% %time%] device offline (ip %BOXIP%), skip>>"%DIR%\unlock-tomorrow.log"
exit /b 0
:online
echo [%date% %time%] device online at %DEV%>>"%DIR%\unlock-tomorrow.log"
"%ADB%" -s %DEV% shell "cat %CFG%" > "%TEMP%\rg_cfgU.txt" 2>&1
findstr /C:"required" "%TEMP%\rg_cfgU.txt" | findstr /C:"99" >nul 2>&1
if errorlevel 1 (
  echo [%date% %time%] not locked, nothing to do>>"%DIR%\unlock-tomorrow.log"
  schtasks /delete /tn RestGuard-UnlockTomorrow /f >nul 2>&1
  schtasks /delete /tn RestGuard-LockTonight /f >nul 2>&1
  exit /b 0
)
"%ADB%" -s %DEV% push "%DIR%\cfg-restore.xml" /data/local/tmp/cfg-restore.xml >nul 2>&1
"%ADB%" -s %DEV% shell "cat /data/local/tmp/cfg-restore.xml > %CFG%" >nul 2>&1
"%ADB%" -s %DEV% shell "am force-stop com.family.restguard" >nul 2>&1
"%ADB%" -s %DEV% shell "am startservice -n com.family.restguard/.QuizService" >nul 2>&1
ping -n 6 127.0.0.1 >nul
"%ADB%" -s %DEV% shell "cat %CFG%" > "%TEMP%\rg_cfgU2.txt" 2>&1
findstr /C:"required" "%TEMP%\rg_cfgU2.txt" | findstr /C:"3" >nul 2>&1
if errorlevel 1 (
  echo [%date% %time%] restore FAILED, retry next run>>"%DIR%\unlock-tomorrow.log"
  exit /b 0
)
echo [%date% %time%] restored to 3 questions OK, tasks removed>>"%DIR%\unlock-tomorrow.log"
schtasks /delete /tn RestGuard-UnlockTomorrow /f >nul 2>&1
schtasks /delete /tn RestGuard-LockTonight /f >nul 2>&1
exit /b 0