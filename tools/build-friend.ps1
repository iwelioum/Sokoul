# Builds the TV/tablet APK for someone else: no key of yours inside (SOKOUL_NO_KEYS=1), then proves it by looking for
# each value of your keys file in the APK's bytes. Prints only service names, never a value.
# Output: build-output\tv\sokoul-tv-friend.apk. Each person then adds their own keys in the app (or their account).
# 'Continue': Gradle writes notes on stderr, which PowerShell 5.1 would turn into errors. Exit codes are checked.
$ErrorActionPreference = 'Continue'
$root = Split-Path $PSScriptRoot -Parent
$keysFile = if ($env:SOKOUL_KEYS_FILE) { $env:SOKOUL_KEYS_FILE } else { Join-Path $HOME '.sokoul-private\tv-keys.properties' }
$saved = $env:SOKOUL_KEYS_FILE
try {
    Remove-Item Env:SOKOUL_KEYS_FILE -ErrorAction SilentlyContinue
    $env:SOKOUL_NO_KEYS = '1'
    & (Join-Path $PSScriptRoot 'build-tv.ps1')
    if ($LASTEXITCODE -ne 0) { Write-Host 'Build failed.' -ForegroundColor Red; exit 1 }
} finally {
    Remove-Item Env:SOKOUL_NO_KEYS -ErrorAction SilentlyContinue
    if ($saved) { $env:SOKOUL_KEYS_FILE = $saved }
}
$apk = Join-Path $root 'build-output\tv\outputs\apk\release\tv-release.apk'
$out = Join-Path $root 'build-output\tv\sokoul-tv-friend.apk'
if (!(Test-Path $apk)) { Write-Host 'No APK produced.' -ForegroundColor Red; exit 1 }
Copy-Item $apk $out -Force

# The check: no value of your keys file appears in any file of the APK.
$found = @()
if (Test-Path $keysFile) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($out)
    try {
        $blobs = foreach ($e in $zip.Entries) {
            $s = $e.Open(); $m = New-Object IO.MemoryStream; $s.CopyTo($m); $s.Dispose()
            [Text.Encoding]::GetEncoding(28591).GetString($m.ToArray())
        }
    } finally { $zip.Dispose() }
    foreach ($line in Get-Content $keysFile) {
        if ($line -match '^\s*sokoul\.key\.([^=\s]+)\s*=\s*(.+?)\s*$' -and $Matches[2].Length -ge 8) {
            $name = $Matches[1]; $value = $Matches[2]
            if ($blobs | Where-Object { $_.Contains($value) }) { $found += $name }
        }
    }
}
if ($found.Count -gt 0) {
    Remove-Item $out -Force
    Write-Host "STOP: keys found in the APK ($($found -join ', ')). Deleted." -ForegroundColor Red
    exit 1
}
Write-Host "OK: $out has none of your keys." -ForegroundColor Green
