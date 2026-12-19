@echo off
rem Starts the Alex Photos server, and starts it again if it ever stops.
rem Settings (the data folder and port) can go in a file called settings.cmd next to this one.
cd /d "%~dp0"
if exist "%~dp0settings.cmd" call "%~dp0settings.cmd"
if "%ALEX_PHOTOS_DATA%"=="" set "ALEX_PHOTOS_DATA=%~dp0data"
if not exist "%ALEX_PHOTOS_DATA%" mkdir "%ALEX_PHOTOS_DATA%"

:again
echo %date% %time% starting the server >> "%ALEX_PHOTOS_DATA%\server.log"
node src\main.ts >> "%ALEX_PHOTOS_DATA%\server.log" 2>&1
echo %date% %time% the server stopped; starting it again in 10 seconds >> "%ALEX_PHOTOS_DATA%\server.log"
rem "ping" is used as a pause because "timeout" does not work when started at boot with no one logged in.
ping -n 11 127.0.0.1 >nul
goto again
