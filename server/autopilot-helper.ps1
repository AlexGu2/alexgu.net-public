# Carries out the dashboard's trading autopilot On/Off requests. Runs every minute as Alex (not as SYSTEM, like the
# photos server), because the autopilot needs Alex's own login to Claude Code. Set it up once with
# setup-autopilot-helper.cmd.
#
# It reads request.json that the server leaves in the data folder, runs the trading project's own
# scripts\firm.ps1 on|off, deletes the request, and then writes what `firm.ps1 status` says to status.json for the
# dashboard. Only the words "on" and "off" are ever passed on; anything else is ignored.
param(
    [string]$Folder = "C:\AlexPhotosData\autopilot",
    [string]$TradingFolder = "$env:USERPROFILE\Documents\trading"
)

$ErrorActionPreference = "Stop"
# A request older than this is not carried out: the PC may have been off, and nobody is waiting for it any more.
$OldestRequestMinutes = 10
$firm = Join-Path $TradingFolder "scripts\firm.ps1"
$requestFile = Join-Path $Folder "request.json"
$statusFile = Join-Path $Folder "status.json"
New-Item -ItemType Directory -Force -Path $Folder | Out-Null

function Get-NowMilliseconds {
    [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
}

function Invoke-Firm([string]$Command) {
    $output = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $firm $Command 2>&1
    @($output | ForEach-Object { "$_" })
}

$lastResult = ""
if (Test-Path $statusFile) {
    try {
        $lastResult = [string](Get-Content -Raw $statusFile | ConvertFrom-Json).lastResult
    } catch {
        $lastResult = ""
    }
}

if (Test-Path $requestFile) {
    try {
        $request = Get-Content -Raw $requestFile | ConvertFrom-Json
        $ageMinutes = ((Get-NowMilliseconds) - [long]$request.at) / 60000
        if ($request.wanted -ne "on" -and $request.wanted -ne "off") {
            $lastResult = "Ignored a request that was neither on nor off."
        } elseif ($ageMinutes -gt $OldestRequestMinutes) {
            $lastResult = "Ignored a request to turn it $($request.wanted), because it was $([int]$ageMinutes) minutes old."
        } else {
            $lastResult = (Invoke-Firm $request.wanted) -join " "
        }
    } catch {
        $lastResult = "Could not read the request: $($_.Exception.Message)"
    }
    Remove-Item -Force $requestFile
}

if (Test-Path $firm) {
    $lines = Invoke-Firm "status"
} else {
    $lines = @("The trading project was not found at $TradingFolder.")
}
$status = [ordered]@{ lines = [object[]]@($lines); checkedAt = (Get-NowMilliseconds); lastResult = $lastResult }
ConvertTo-Json -InputObject $status -Compress | Set-Content -Encoding UTF8 -Path "$statusFile.part"
Move-Item -Force "$statusFile.part" $statusFile
