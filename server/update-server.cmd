@echo off
rem Brings the server on this PC up to date from GitHub and restarts it. Right-click it and choose "Run as administrator".
rem It needs the project to have been cloned with Git (see "Updating the server later" in docs\spare-pc-setup.md).
cd /d "%~dp0"

net session >nul 2>&1
if errorlevel 1 (
  echo Please right-click this file and choose "Run as administrator", so it can restart the server.
  pause
  exit /b 1
)

echo Getting the newest version from GitHub...
git pull --ff-only
if errorlevel 1 (
  echo.
  echo Could not update. If GitHub asked you to sign in, do that and run this again.
  echo If it says local changes would be overwritten, tell Claude what it printed.
  pause
  exit /b 1
)

echo.
echo Installing anything new the server needs...
call npm install --omit=dev
if errorlevel 1 (
  echo npm could not finish. The server was not restarted.
  pause
  exit /b 1
)

echo.
echo Restarting the server...
schtasks /End /TN "Alex Photos Server" >nul 2>&1
schtasks /Run /TN "Alex Photos Server"
if errorlevel 1 (
  echo The task "Alex Photos Server" could not be started. Restart the PC, or start start-server.cmd by hand.
  pause
  exit /b 1
)

echo.
echo Done. The server is up to date and running.
pause
