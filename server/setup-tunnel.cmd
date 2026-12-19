@echo off
rem Connects this computer's server to https://photos.alexgu.net through a Cloudflare Tunnel, and makes the
rem tunnel start by itself when the computer turns on. Run setup-pc.cmd first.
rem Double-click it. It asks for administrator permission, because starting at boot needs that.

net session >nul 2>&1
if errorlevel 1 (
  echo Asking for administrator permission...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)

set "TUNNEL_DIR=C:\AlexPhotosTunnel"
set "TUNNEL_NAME=alex-photos-desktop"
set "SITE_NAME=photos.alexgu.net"
if not exist "%TUNNEL_DIR%" mkdir "%TUNNEL_DIR%"

echo.
echo Step 1 of 5: getting cloudflared, Cloudflare's tunnel program
if exist "%TUNNEL_DIR%\cloudflared.exe" (
  echo Already downloaded.
) else (
  echo Downloading about 52 MB from Cloudflare's official GitHub releases...
  curl -L -o "%TUNNEL_DIR%\cloudflared.exe" https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe
  if errorlevel 1 goto failed
)

echo.
echo Step 2 of 5: signing in to Cloudflare
echo A browser page opens. Log in if it asks, click alexgu.net, then click Authorize.
"%TUNNEL_DIR%\cloudflared.exe" tunnel login
if errorlevel 1 goto failed

echo.
echo Step 3 of 5: creating this computer's tunnel and pointing %SITE_NAME% at it
if exist "%TUNNEL_DIR%\credentials.json" del "%TUNNEL_DIR%\credentials.json"
"%TUNNEL_DIR%\cloudflared.exe" tunnel create --credentials-file "%TUNNEL_DIR%\credentials.json" %TUNNEL_NAME%
if errorlevel 1 goto failed
for /f "usebackq" %%i in (`powershell -NoProfile -Command "(Get-Content -Raw '%TUNNEL_DIR%\credentials.json' | ConvertFrom-Json).TunnelID"`) do set TUNNEL_ID=%%i
if "%TUNNEL_ID%"=="" goto failed
"%TUNNEL_DIR%\cloudflared.exe" tunnel route dns --overwrite-dns %TUNNEL_NAME% %SITE_NAME%
if errorlevel 1 goto failed
(
  echo tunnel: %TUNNEL_ID%
  echo credentials-file: %TUNNEL_DIR%\credentials.json
  echo.
  echo ingress:
  echo   - hostname: %SITE_NAME%
  echo     service: http://127.0.0.1:8080
  echo   - service: http_status:404
) > "%TUNNEL_DIR%\config.yml"

echo.
echo Step 4 of 5: making the tunnel start by itself at boot, and starting it now
schtasks /Create /TN "Alex Photos Tunnel" /TR "%~dp0start-tunnel.cmd" /SC ONSTART /RU SYSTEM /RL HIGHEST /F
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0remove-time-limit.ps1" "Alex Photos Tunnel"
schtasks /End /TN "Alex Photos Tunnel" >nul 2>&1
schtasks /Run /TN "Alex Photos Tunnel"
ping -n 16 127.0.0.1 >nul

echo.
echo Step 5 of 5: checking from the internet
curl -s https://%SITE_NAME%/api/health
echo.
echo.
echo It should print something like  {"ok":true,"authRequired":true,"items":0}
echo If it is empty or an error, wait 30 seconds and run:  curl https://%SITE_NAME%/api/health
pause
exit /b 0

:failed
echo.
echo Something went wrong in the step above. Copy what this window says and tell Claude.
pause
exit /b 1
