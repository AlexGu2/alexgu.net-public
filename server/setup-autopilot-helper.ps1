# Sets up the task that carries out the dashboard's trading autopilot On/Off button: autopilot-helper.ps1, run every
# minute as the Windows user who runs this, while they are logged in, with no window. Run it once, as yourself (not
# as administrator):
#   powershell -ExecutionPolicy Bypass -File setup-autopilot-helper.ps1
$ErrorActionPreference = "Stop"
$name = "Alex Trading Autopilot Helper"
$helper = Join-Path $PSScriptRoot "autopilot-helper.ps1"

# conhost --headless keeps a console window from flashing up every minute.
$action = New-ScheduledTaskAction -Execute "conhost.exe" `
    -Argument "--headless powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$helper`""
$trigger = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 1)
$settings = New-ScheduledTaskSettingsSet -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 5) `
    -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
$principal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) `
    -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $name -Action $action -Trigger $trigger -Settings $settings -Principal $principal `
    -Force | Out-Null
Start-ScheduledTask -TaskName $name
Write-Host "$name is set up: it runs every minute while you are logged in."
