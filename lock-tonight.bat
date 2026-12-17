@echo off
setlocal enabledelayedexpansion
set ADB=C:\Users\user\platform-tools\adb.exe
set DIR=D:\android-dev\projects\restguard
set CFG=/data/data/com.family.restguard/shared_prefs/cfg.xml
set LOG=%DIR%\lock-tonight.log
set TASK=RestGuard-LockTonight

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

"%ADB%" -s %DEV% shell "cat %CFG%" > "%TEMP%\rg_cfgL.txt" 2>&1
findstr /C:"required" "%TEMP%\rg_cfgL.txt" | findstr /C:"99" >nul 2>&1
if errorlevel 1 goto :needlock

"%ADB%" -s %DEV% shell "dumpsys window" > "%TEMP%\rg_win.txt" 2>&1
findstr /C:"mCurrentFocus" "%TEMP%\rg_win.txt" | findstr /C:"com.family.restguard" >nul 2>&1
if not errorlevel 1 (
  echo [%date% %time%] locked, overlay present>>"%LOG%"
  exit /b 0
)
"%ADB%" -s %DEV% shell "am startservice -n com.family.restguard/.QuizService --es cmd pop" >nul 2>&1
echo [%date% %time%] required already 99, re-popped overlay>>"%LOG%"
exit /b 0

:needlock
"%ADB%" -s %DEV% push "%DIR%\cfg-lock.xml" /data/local/tmp/cfg-lock.xml >nul 2>&1
"%ADB%" -s %DEV% shell "cat /data/local/tmp/cfg-lock.xml > %CFG%" >nul 2>&1
"%ADB%" -s %DEV% shell "am force-stop com.family.restguard" >nul 2>&1
"%ADB%" -s %DEV% shell "am startservice -n com.family.restguard/.QuizService --es cmd pop" >nul 2>&1
ping -n 6 127.0.0.1 >nul
"%ADB%" -s %DEV% shell "cat %CFG%" > "%TEMP%\rg_cfgL2.txt" 2>&1
findstr /C:"required" "%TEMP%\rg_cfgL2.txt" | findstr /C:"99" >nul 2>&1
if errorlevel 1 (
  echo [%date% %time%] lock FAILED>>"%LOG%"
  exit /b 0
)
echo [%date% %time%] LOCKED 99 questions, overlay requested>>"%LOG%"
exit /b 0

:offline
echo [%date% %time%] device offline (ip %BOXIP%), skip>>"%LOG%"
exit /b 0