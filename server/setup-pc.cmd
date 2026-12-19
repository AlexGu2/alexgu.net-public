@echo off
rem Sets up the Alex Photos server on this computer, running from the folder this file is in: picks where the
rem photos are kept, asks for a password, and makes the server start by itself when the computer turns on.
rem Double-click it. It asks for administrator permission, because starting at boot needs that.

net session >nul 2>&1
if errorlevel 1 (
  echo Asking for administrator permission...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)
cd /d "%~dp0"

echo.
echo Step 1 of 4: checking Node.js
where node >nul 2>&1
if errorlevel 1 (
  echo Node.js is not installed. Install the LTS version from https://nodejs.org with the default options,
  echo then double-click this file again.
  pause
  exit /b 1
)
for /f %%v in ('node -p "parseInt(process.versions.node)"') do set NODE_MAJOR=%%v
if %NODE_MAJOR% LSS 24 (
  echo Node.js %NODE_MAJOR% is too old; version 24 or newer is needed. Install the LTS version from https://nodejs.org,
  echo then double-click this file again.
  pause
  exit /b 1
)
echo Node.js %NODE_MAJOR% is fine.

echo.
echo Step 2 of 4: choosing where the photos are kept
if not exist "%~dp0settings.cmd" (
  echo set "ALEX_PHOTOS_DATA=C:\AlexPhotosData"> "%~dp0settings.cmd"
  echo set PORT=8080>> "%~dp0settings.cmd"
)
call "%~dp0settings.cmd"
if not exist "%ALEX_PHOTOS_DATA%" mkdir "%ALEX_PHOTOS_DATA%"
echo Photos will be kept in %ALEX_PHOTOS_DATA%

echo.
echo Step 3 of 4: the password
if exist "%ALEX_PHOTOS_DATA%\auth.json" (
  echo A password is already set.
) else (
  echo Choose the password for your server. Nothing shows while you type. You type it twice.
  node src\set-password.ts
)

echo.
echo Step 4 of 4: making the server start by itself at boot, and starting it now
schtasks /Create /TN "Alex Photos Server" /TR "%~dp0start-server.cmd" /SC ONSTART /RU SYSTEM /RL HIGHEST /F
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0remove-time-limit.ps1" "Alex Photos Server"
echo Keeping this computer awake so the server is always there.
powercfg /change standby-timeout-ac 0
schtasks /End /TN "Alex Photos Server" >nul 2>&1
schtasks /Run /TN "Alex Photos Server"
ping -n 8 127.0.0.1 >nul

echo.
echo Checking the server on this computer:
curl -s http://127.0.0.1:8080/api/health
echo.
echo.
echo It should print something like  {"ok":true,"authRequired":true,"items":0}
echo Next: double-click setup-tunnel.cmd in this same folder.
pause
