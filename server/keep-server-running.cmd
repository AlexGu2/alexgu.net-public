@echo off
rem Removes the 3-day time limit from the server and tunnel tasks, then starts both. Only needed once on a computer
rem set up before setup-pc.cmd and setup-tunnel.cmd did this themselves.
rem Double-click it. It asks for administrator permission.

net session >nul 2>&1
if errorlevel 1 (
  echo Asking for administrator permission...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)

for %%t in ("Alex Photos Server" "Alex Photos Tunnel") do (
  powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0remove-time-limit.ps1" %%t
  if errorlevel 1 goto failed
  schtasks /Run /TN %%t
)
ping -n 16 127.0.0.1 >nul

echo.
echo Checking the server from the internet:
curl -s https://photos.alexgu.net/api/health
echo.
echo It should print something like  {"ok":true,"authRequired":true,"items":0}
pause
exit /b 0

:failed
echo.
echo Something went wrong above. Copy what this window says and tell Claude.
pause
exit /b 1
