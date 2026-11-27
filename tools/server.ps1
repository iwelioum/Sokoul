<#
Sokoul server helper (Windows). See docs/server.md.

  .\tools\server.ps1 run                      Start the server in this window (gradlew :server:run).
  .\tools\server.ps1 install-service          Print the steps to start it at log-on (installs nothing).
  .\tools\server.ps1 backup [-To <folder>]    A sealed backup now (database + vault key, AES-256-GCM), as the server
                                              makes once a day; without the installed server, a plain copy of the database.
  .\tools\server.ps1 restore -From <file.sokbak> [-Key <backup.key>] [-WithKey]
                                              Put a sealed backup in place. Stops and restarts the "Sokoul server" task
                                              (administrator PowerShell). -WithKey also replaces the vault key.
  .\tools\server.ps1 export-backup-key -To <folder>
                                              Copy the backup key to a removable drive: without it no backup opens.
  .\tools\server.ps1 move-key [-To <folder>]  Move the vault key out of the data folder (default %APPDATA%\SokoulServerKey)
                                              and point vault.keyFile at it. The old file stays until you delete it.
  .\tools\server.ps1 export-key -To <folder>  Copy the vault key to a removable drive: the only way to recover the
                                              stored keys if this PC's disk dies. Keep that drive away from the PC.
  .\tools\server.ps1 tunnel [-Hostname sokoul.example.com] [-Email you@example.com]
                                              Print the Cloudflare Tunnel + Access steps (runs nothing).

Nothing here prints a key. The config file is $env:SOKOUL_SERVER_CONFIG, or %LOCALAPPDATA%\SokoulServer\server.properties.
#>
param(
    [Parameter(Position = 0)][ValidateSet('run', 'install-service', 'backup', 'restore', 'move-key', 'export-key', 'export-backup-key', 'tunnel')][string]$Command = 'run',
    [string]$To,
    [string]$From,
    [string]$Key,
    [switch]$WithKey,
    [string]$Hostname = 'sokoul.example.com',
    [string]$Email = 'you@example.com'
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot

function Get-ConfigFile {
    if ($env:SOKOUL_SERVER_CONFIG) { return $env:SOKOUL_SERVER_CONFIG }
    return Join-Path $env:LOCALAPPDATA 'SokoulServer\server.properties'
}

# Reads one key of the properties file (env override first), without printing anything.
function Get-Setting([string]$Key, [string]$EnvName, [string]$Default) {
    $fromEnv = [Environment]::GetEnvironmentVariable($EnvName)
    if ($fromEnv) { return $fromEnv }
    $file = Get-ConfigFile
    if (Test-Path $file) {
        foreach ($line in Get-Content $file) {
            if ($line -match "^\s*$([regex]::Escape($Key))\s*[=:]\s*(.*?)\s*$") { return $Matches[1] }
        }
    }
    return $Default
}

function Get-DataDir { Get-Setting 'dataDir' 'SOKOUL_SERVER_DATA_DIR' (Split-Path -Parent (Get-ConfigFile)) }
function Get-Port { Get-Setting 'port' 'SOKOUL_SERVER_PORT' '25570' }
function Get-KeyFile { Get-Setting 'vault.keyFile' 'SOKOUL_SERVER_VAULT_KEY_FILE' (Join-Path (Split-Path -Parent (Get-ConfigFile)) 'vault.key') }

# The installed server's launcher (tools/install-server.ps1), or the build's when not installed yet.
function Get-ServerBat {
    $installed = Join-Path $env:LOCALAPPDATA 'SokoulServer\app\bin\server.bat'
    if (Test-Path $installed) { return $installed }
    $buildRoot = if ($env:SOKOUL_BUILD_ROOT) { $env:SOKOUL_BUILD_ROOT } else { Join-Path $repo 'build-output' }
    $built = Join-Path $buildRoot 'server\install\server\bin\server.bat'
    if (Test-Path $built) { return $built }
    return $null
}

# Copies the 32-byte vault key to $Target with owner-only access and checks the copy byte for byte. Prints no key.
function Copy-VaultKey([string]$Target) {
    $source = Get-KeyFile
    if (-not (Test-Path $source)) { throw "No vault key at $source" }
    if (Test-Path $Target) { throw "$Target already exists: nothing was overwritten" }
    New-Item -ItemType Directory -Force (Split-Path -Parent $Target) | Out-Null
    Copy-Item $source $Target
    $a = [IO.File]::ReadAllBytes($source)
    $b = [IO.File]::ReadAllBytes($Target)
    if ($a.Length -ne 32 -or $b.Length -ne 32 -or -not [Linq.Enumerable]::SequenceEqual($a, $b)) {
        Remove-Item $Target -Force
        throw "The copy does not match the key: nothing was changed"
    }
    # Owner only, nothing inherited (as the server creates it).
    & icacls $Target /inheritance:r /grant:r "$($env:USERNAME):F" | Out-Null
    return $source
}

switch ($Command) {
    'run' {
        Push-Location $repo
        try { & .\gradlew.bat :server:run --console=plain } finally { Pop-Location }
    }

    'install-service' {
        $buildRoot = if ($env:SOKOUL_BUILD_ROOT) { $env:SOKOUL_BUILD_ROOT } else { Join-Path $repo 'build-output' }
        $bat = Join-Path $buildRoot 'server\install\server\bin\server.bat'
        @"
Start the Sokoul server at log-on (Windows). Nothing below has been run.

1. Build a standalone copy of the server:
     .\gradlew.bat :server:installDist
   It lands in $(Split-Path -Parent (Split-Path -Parent $bat))

2. Copy that folder somewhere stable outside OneDrive, for example:
     robocopy "$(Split-Path -Parent (Split-Path -Parent $bat))" "$env:LOCALAPPDATA\SokoulServer\app" /MIR

3. Recommended: start it at boot, before anyone logs on, restarted after a crash (administrator PowerShell):
     .\tools\autostart.ps1
   Or, without admin rights, a task that starts it when you log on:
     schtasks /Create /TN "Sokoul server" /SC ONLOGON /RL LIMITED /TR "\"$env:LOCALAPPDATA\SokoulServer\app\bin\server.bat\""

4. Start it now and check it answers:
     schtasks /Run /TN "Sokoul server"
     curl.exe http://127.0.0.1:$(Get-Port)/health

To remove it: schtasks /Delete /TN "Sokoul server" /F
cloudflared runs as its own service: see '.\tools\server.ps1 tunnel'.
"@ | Write-Output
    }

    'backup' {
        $bat = Get-ServerBat
        if ($bat -and -not $To) {
            & $bat backup
            if ($LASTEXITCODE -ne 0) { throw "The sealed backup failed ($LASTEXITCODE)" }
            return
        }
        $db = Join-Path (Get-DataDir) 'sokoul-server.db'
        if (-not (Test-Path $db)) { throw "No database at $db" }
        $dest = if ($To) { $To } else { Join-Path (Get-DataDir) 'backups' }
        New-Item -ItemType Directory -Force $dest | Out-Null
        $target = Join-Path $dest ("sokoul-server-{0}.db" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
        $sqlite = Get-Command sqlite3 -ErrorAction SilentlyContinue
        if ($sqlite) {
            # Online backup: consistent even while the server is writing (WAL).
            & $sqlite.Source $db ".backup '$($target -replace "'", "''")'"
            if ($LASTEXITCODE -ne 0) { throw "sqlite3 .backup failed" }
        } else {
            $running = Get-NetTCPConnection -State Listen -LocalPort ([int](Get-Port)) -ErrorAction SilentlyContinue
            if ($running) {
                throw "sqlite3 is not installed and the server is running on port $(Get-Port). Stop it first (or install sqlite3, e.g. 'winget install SQLite.SQLite'), then run backup again."
            }
            # Stopped server: the WAL was checkpointed on close; copy any leftover -wal/-shm with it.
            Copy-Item $db $target
            foreach ($suffix in '-wal', '-shm') {
                if (Test-Path "$db$suffix") { Copy-Item "$db$suffix" "$target$suffix" }
            }
        }
        Write-Output "Backup written: $target"
    }

    'move-key' {
        $folder = if ($To) { $To } else { Join-Path $env:APPDATA 'SokoulServerKey' }
        $target = Join-Path $folder 'vault.key'
        $old = Copy-VaultKey $target
        $config = Get-ConfigFile
        $lines = @()
        if (Test-Path $config) { $lines = @(Get-Content $config | Where-Object { $_ -notmatch '^\s*vault\.keyFile\s*[=:]' }) }
        $lines += "vault.keyFile=$($target -replace '\\', '/')"
        Set-Content -Path $config -Value $lines -Encoding ascii
        @"
Vault key copied to $target and vault.keyFile set in $config.
Restart the server: it must start and show your keys as before.
Then delete the old copy yourself:  Remove-Item "$old"
"@ | Write-Output
    }

    'restore' {
        if (-not $From) { throw "Give the backup file, for example: -From E:\SokoulBackups\sokoul-server-20261127-030000.sokbak" }
        $bat = Get-ServerBat
        if (-not $bat) { throw "No server build: run .\tools\install-server.ps1 first" }
        $taskName = 'Sokoul server'
        $task = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
        $wasRunning = $task -and $task.State -eq 'Running'
        if ($wasRunning) {
            $admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
            if (-not $admin) { throw "The '$taskName' task is running: run this in an administrator PowerShell." }
            Stop-ScheduledTask -TaskName $taskName
            # The keep-alive loop's java may outlive the task.
            $listener = Get-NetTCPConnection -State Listen -LocalPort ([int](Get-Port)) -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($listener) { Stop-Process -Id $listener.OwningProcess -Force; Start-Sleep -Seconds 2 }
        }
        $arguments = @('restore', $From)
        if ($Key) { $arguments += @('--key', $Key) }
        if ($WithKey) { $arguments += '--with-key' }
        try {
            & $bat @arguments
            if ($LASTEXITCODE -ne 0) { throw "Restore refused ($LASTEXITCODE): the current database is untouched" }
        } finally {
            if ($wasRunning) { Start-ScheduledTask -TaskName $taskName; Write-Output "Task '$taskName' started again." }
        }
    }

    'export-backup-key' {
        if (-not $To) { throw "Give the removable drive's folder, for example: -To E:\SokoulKey" }
        $source = Get-Setting 'backup.keyFile' 'SOKOUL_SERVER_BACKUP_KEY_FILE' (Join-Path (Split-Path -Parent (Get-KeyFile)) 'backup.key')
        if (-not (Test-Path $source)) { throw "No backup key yet at ${source}: it is created with the first backup (.\tools\server.ps1 backup)" }
        $target = Join-Path $To 'backup.key'
        if (Test-Path $target) { throw "$target already exists: nothing was overwritten" }
        New-Item -ItemType Directory -Force $To | Out-Null
        Copy-Item $source $target
        if (-not [Linq.Enumerable]::SequenceEqual([IO.File]::ReadAllBytes($source), [IO.File]::ReadAllBytes($target))) {
            Remove-Item $target -Force
            throw "The copy does not match the key: nothing was kept"
        }
        Write-Output "Backup key copied to $target. Keep that drive away from this PC: with it, a backup opens."
    }

    'export-key' {
        if (-not $To) { throw "Give the removable drive's folder, for example: -To E:\SokoulKey" }
        $target = Join-Path $To ("vault-{0}.key" -f (Get-Date -Format 'yyyyMMdd'))
        Copy-VaultKey $target | Out-Null
        Write-Output "Vault key copied to $target. Unplug the drive and keep it away from this PC."
    }

    'tunnel' {
        $port = Get-Port
        @"
Cloudflare Tunnel + Access for the Sokoul server (free plan). Nothing below has been run.
Hostname: $Hostname   Allowed e-mail: $Email   Local port: $port

A. Tunnel (cloudflared, on this PC)
  1. winget install --id Cloudflare.cloudflared
  2. cloudflared tunnel login                       (pick the zone that holds $Hostname)
  3. cloudflared tunnel create sokoul               (note the tunnel UUID it prints)
  4. cloudflared tunnel route dns sokoul $Hostname
  5. Write %USERPROFILE%\.cloudflared\config.yml:
       tunnel: <TUNNEL-UUID>
       credentials-file: C:\Users\<you>\.cloudflared\<TUNNEL-UUID>.json
       ingress:
         - hostname: $Hostname
           service: http://127.0.0.1:$port
         - service: http_status:404
  6. Test it:     cloudflared tunnel run sokoul
     As a service (admin PowerShell): cloudflared service install

B. Access application (Cloudflare Zero Trust dashboard, one.dash.cloudflare.com)
  1. Settings > Authentication > Login methods: keep "One-time PIN".
  2. Access > Applications > Add an application > Self-hosted.
     Name: Sokoul   Domain: $Hostname   Session duration: 1 month.
  3. Policy: Action "Allow", Include > Emails > $Email   (nobody else).
  4. Save, open the application again and copy its "Application Audience (AUD) Tag".
  5. Your team domain is shown under Settings > Custom pages: <team>.cloudflareaccess.com

C. Tell the server (edit $(Get-ConfigFile)):
       access.teamDomain=<team>.cloudflareaccess.com
       access.audience=<AUD tag>
   Restart the server. From now on every request except /health must carry Cloudflare's signed assertion.

D. Check from a phone on mobile data: https://$Hostname/health answers only after the e-mail code,
   and https://$Hostname/api/me answers 401 (no Sokoul account yet).
"@ | Write-Output
    }
}
