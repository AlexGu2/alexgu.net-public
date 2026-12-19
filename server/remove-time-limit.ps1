# Lets a scheduled task run for as long as it likes. Windows gives a new task a limit of 3 days and then stops
# it, which took the server and the tunnel offline. Needs administrator permission.
#   powershell -ExecutionPolicy Bypass -File remove-time-limit.ps1 "Alex Photos Server"
param([Parameter(Mandatory)][string]$TaskName)

$ErrorActionPreference = "Stop"
$task = Get-ScheduledTask -TaskName $TaskName
$task.Settings.ExecutionTimeLimit = "PT0S"
Set-ScheduledTask -InputObject $task | Out-Null

$limit = (Get-ScheduledTask -TaskName $TaskName).Settings.ExecutionTimeLimit
if ($limit -ne "PT0S") {
    Write-Error "$TaskName still has a time limit of $limit."
}
Write-Host "$TaskName has no time limit now."
