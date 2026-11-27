<#
Starts the Sokoul server when Windows starts, before anyone logs on, and starts it again after a crash
(openspec/changes/resilience). Run it yourself in an administrator PowerShell: it changes system settings.

  .\tools\autostart.ps1            Shows what it will do, then asks before each change.
  .\tools\autostart.ps1 -Remove    Removes the startup task (asks first).
  .\tools\autostart.ps1 -Yes       As the first, answering yes to every question.

What it sets:
  - keep-alive.ps1 next to the server copy (%LOCALAPPDATA%\SokoulServer\app): it starts bin\server.bat and starts
    it again 10 seconds after it stops, crash, kill or clean stop. Task Scheduler's own restart only covers a task
    that fails to launch, so the loop does the real work.
  - Task "Sokoul server": at startup, as you, without storing your password (S4U logon), no time limit, runs that
    loop. The server copy is the one '.\tools\server.ps1 install-service' describes.
  - Optional: no sleep while on mains power (powercfg), so the PC keeps serving.
It never prints a key and touches no Sokoul data.
#>
param([switch]$Remove, [switch]$Yes)
$ErrorActionPreference = 'Stop'
$taskName = 'Sokoul server'
$app = Join-Path $env:LOCALAPPDATA 'SokoulServer\app'
$bat = Join-Path $app 'bin\server.bat'
$loop = Join-Path $app 'keep-alive.ps1'

$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin) { throw 'Open PowerShell as administrator (right click > Run as administrator), then run this again.' }

function Confirm-Step([string]$Question) {
    # -Yes: the owner answered yes to every question in advance.
    if ($Yes) { Write-Host "$Question yes (-Yes)"; return $true }
    $answer = Read-Host "$Question [o/N]"
    return $answer -match '^(o|oui|y|yes)$'
}

$existing = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue

if ($Remove) {
    if (-not $existing) { Write-Output "No task '$taskName': nothing to remove."; return }
    if (Confirm-Step "Stop and remove the task '$taskName'?") {
        Stop-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
        Unregister-ScheduledTask -TaskName $taskName -Confirm:$false
        Write-Output "Task removed. The server no longer starts by itself."
    }
    return
}

if (-not (Test-Path $bat)) {
    throw "No server copy at $bat. Build and copy it first: .\tools\server.ps1 install-service (steps 1 and 2)."
}

$user = "$env:USERDOMAIN\$env:USERNAME"
$replaces = if ($existing) { "It replaces the existing task of that name." } else { 'No task of that name exists yet.' }
@"
Planned:
  1. Write $loop (starts the server, and again 10 s after it stops).
  2. Task '$taskName' at startup, as $user (S4U: no password stored), runs that loop, hidden.
     Restarted every minute if it fails to launch; no time limit; also on battery. $replaces
  3. Optional: never sleep on mains power (powercfg /change standby-timeout-ac 0).
"@ | Write-Output

if (Confirm-Step 'Create the keep-alive loop and the startup task?') {
    Set-Content -Path $loop -Encoding utf8 -Value @'
# Written by tools/autostart.ps1: keeps the Sokoul server running.
$bat = Join-Path $PSScriptRoot 'bin\server.bat'
while ($true) {
    & $bat
    Start-Sleep -Seconds 10
}
'@
    $action = New-ScheduledTaskAction -Execute 'powershell.exe' `
        -Argument "-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$loop`"" `
        -WorkingDirectory $app
    $trigger = New-ScheduledTaskTrigger -AtStartup
    $principal = New-ScheduledTaskPrincipal -UserId $user -LogonType S4U -RunLevel Limited
    $settings = New-ScheduledTaskSettingsSet -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) `
        -ExecutionTimeLimit ([TimeSpan]::Zero) -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
        -MultipleInstances IgnoreNew
    Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
    Write-Output "Task '$taskName' created. Start it now with: Start-ScheduledTask -TaskName '$taskName'"
    Write-Output "Then check: curl.exe http://127.0.0.1:25570/health  (expects {""status"":""ok"",...})"
    Write-Output "To stop the server for good: Stop-ScheduledTask -TaskName '$taskName' (ends the loop and the server)."
}

if (Confirm-Step 'Stop the PC from sleeping while on mains power?') {
    & powercfg /change standby-timeout-ac 0
    if ($LASTEXITCODE -ne 0) { throw 'powercfg failed: nothing else was changed.' }
    Write-Output 'Sleep on mains power: never. Undo with: powercfg /change standby-timeout-ac 30'
}
