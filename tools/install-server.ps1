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
if ($wasRunning) { Stop-ScheduledTask -TaskName $taskName }
# The loop's java may outlive the task: stop the server that serves this port before copying over its jars.
$port = 25570
$listener = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1
if ($listener) {
    # java.exe lives in the JDK: the installed server is recognised by its class path under app\.
    $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$($listener.OwningProcess)" -ErrorAction SilentlyContinue
    if ($proc -and $proc.CommandLine -like "*$app*") { Stop-Process -Id $proc.ProcessId -Force }
}

# /XF keeps keep-alive.ps1 (written by autostart.ps1); /XD web is copied below without the dev tools.
& robocopy $built $app /MIR /XF keep-alive.ps1 /XD web /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy failed ($LASTEXITCODE)" }
& robocopy (Join-Path $repo 'web') (Join-Path $app 'web') /MIR /XD dev /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy of web/ failed ($LASTEXITCODE)" }
Write-Output "Server copied to $app"

if ($task) {
    Start-ScheduledTask -TaskName $taskName
    Write-Output "Task '$taskName' started."
}
