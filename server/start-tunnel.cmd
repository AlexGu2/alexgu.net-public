@echo off
rem Keeps the Cloudflare Tunnel running, and starts it again if it ever stops. Set up by setup-tunnel.cmd.
set "TUNNEL_DIR=C:\AlexPhotosTunnel"

:again
echo %date% %time% starting the tunnel >> "%TUNNEL_DIR%\tunnel.log"
"%TUNNEL_DIR%\cloudflared.exe" --config "%TUNNEL_DIR%\config.yml" tunnel run alex-photos-desktop >> "%TUNNEL_DIR%\tunnel.log" 2>&1
echo %date% %time% the tunnel stopped; starting it again in 10 seconds >> "%TUNNEL_DIR%\tunnel.log"
rem "ping" is used as a pause because "timeout" does not work when started at boot with no one logged in.
ping -n 11 127.0.0.1 >nul
goto again
