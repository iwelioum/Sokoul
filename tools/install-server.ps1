<#
Builds the server and copies it, with the web client, to %LOCALAPPDATA%\SokoulServer\app: the copy that
tools/autostart.ps1 starts at boot (openspec/changes/resilience). Run it again after each update.

  .\tools\install-server.ps1

If the "Sokoul server" task is installed, run it in an administrator PowerShell: the task is stopped for the
copy and started again. Data, config and keys
(%LOCALAPPDATA%\SokoulServer\*.db, server.properties, the vault key) are never touched: only app\ is replaced.
#>
$ErrorActionPreference = 'Continue'
$repo = Split-Path -Parent $PSScriptRoot
$buildRoot = if ($env:SOKOUL_BUILD_ROOT) { $env:SOKOUL_BUILD_ROOT } else { Join-Path $repo 'build-output' }
$built = Join-Path $buildRoot 'server\install\server'
$app = Join-Path $env:LOCALAPPDATA 'SokoulServer\app'
$taskName = 'Sokoul server'

Push-Location $repo
try {
    & .\gradlew.bat :server:installDist --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'The server build failed: nothing was copied.' }
} finally { Pop-Location }
if (-not (Test-Path (Join-Path $built 'bin\server.bat'))) { throw "No build at $built" }

$task = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
# The task runs the server as a separate logon: only an administrator may stop it to replace its files.
if ($task -and -not $admin) { throw "The '$taskName' task is installed: run this in an administrator PowerShell to update the server." }
$wasRunning = $task -and $task.State -eq 'Running'
if ($wasRunning) { Stop-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue }
# Stopping the task does not reliably end its children: the keep-alive loop, cmd (server.bat) and java all
# carry a path under app\ on their command line, so stop every one of them; otherwise the loop restarts java
# and java keeps the jars locked.
$port = 25570
Write-Output 'Stopping the running server...'
Get-CimInstance Win32_Process -ErrorAction SilentlyContinue |
    Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -and $_.CommandLine -like "*$app*" } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
$deadline = (Get-Date).AddSeconds(15)
while ((Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) -and (Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 500
}
$listener = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    throw "Port $port is still held by process $($listener.OwningProcess): stop it, then run this again. Nothing was copied."
}

# /XF keeps keep-alive.ps1 (written by autostart.ps1); /XD web is copied below without the dev tools.
# /R:3 /W:2: a locked file fails in seconds instead of robocopy's default of a million 30-second retries.
Write-Output "Copying the server to $app..."
& robocopy $built $app /MIR /XF keep-alive.ps1 /XD web /R:3 /W:2 /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy failed ($LASTEXITCODE): a file under $app is probably still in use." }
& robocopy (Join-Path $repo 'web') (Join-Path $app 'web') /MIR /XD dev /R:3 /W:2 /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy of web/ failed ($LASTEXITCODE)" }
Write-Output "Server copied to $app"

if ($task) {
    Start-ScheduledTask -TaskName $taskName
    Write-Output "Task '$taskName' started, waiting for the server on port $port..."
    $deadline = (Get-Date).AddSeconds(90)
    $up = $false
    while (-not $up -and (Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 2
        try { $up = (Invoke-WebRequest -UseBasicParsing -TimeoutSec 3 "http://127.0.0.1:$port/").StatusCode -eq 200 } catch {}
    }
    if ($up) { Write-Output "Server is up on http://127.0.0.1:$port/" }
    else { throw "The server did not answer on port $port within 90 s: check %LOCALAPPDATA%\SokoulServer logs." }
}
