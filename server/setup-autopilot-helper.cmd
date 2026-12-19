@echo off
rem Sets up the helper that carries out the dashboard's trading autopilot On/Off button. Double-click it once, as
rem yourself: it does not need administrator permission, because the helper runs as you.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-autopilot-helper.ps1"
pause
