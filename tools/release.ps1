<#
Publishes a new Sokoul version to every device (openspec/changes/forced-updates).

  1. Raise sokoul.version in gradle.properties (for example 1.1.1).
  2. .\tools\release.ps1 -Notes "What changed"

It builds the TV/tablet APK with the private keys, signs the update with ~/.sokoul-private/update-signing.p8, puts it
on the home server (%LOCALAPPDATA%\SokoulServer\updates) and in the account cloud (cloud\updates, then deploy).
Every release is required: devices below it install it before anything else. -Optional only offers it.
-NoDeploy stops before the account cloud's deploy.
The unit tests run first and a failure publishes nothing; -SkipTests is for a release whose tests were just run.
#>
param(
    [string]$Notes = '',
    [switch]$Optional,
    [switch]$NoDeploy,
    [switch]$SkipTests
)
$ErrorActionPreference = 'Stop'

# Windows PowerShell turns a native tool's stderr lines into errors: run them with 'Continue' and judge the exit code.
function Invoke-Tool([string]$Exe, [string[]]$Arguments) {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { & $Exe @Arguments 2>&1 | ForEach-Object { "$_" } } finally { $ErrorActionPreference = $previous }
    return $LASTEXITCODE
}
$root = Split-Path -Parent $PSScriptRoot
$private = Join-Path $HOME '.sokoul-private'
$keysFile = Join-Path $private 'tv-keys.properties'
$updateKey = Join-Path $private 'update-signing.p8'
foreach ($needed in @($keysFile, $updateKey)) {
    if (-not (Test-Path $needed)) { throw "Missing $needed (the owner's private files): nothing was built" }
}

$version = (Select-String -Path (Join-Path $root 'gradle.properties') -Pattern '^sokoul\.version=(.+)$').Matches[0].Groups[1].Value.Trim()
if ($version -notmatch '^\d{1,2}(\.\d{1,2}){0,2}$') { throw "sokoul.version must be like 1.2.3: $version" }
$parts = @($version.Split('.') | ForEach-Object { [int]$_ }) + @(0, 0)
$code = $parts[0] * 10000 + $parts[1] * 100 + $parts[2]

# The version must be higher than the one devices already have, or none of them would take it.
$cloudFolder = Join-Path $root 'cloud\updates\tv'
# cloud\updates is not in git: a worktree has none, so the home server's copy is read too.
foreach ($published in @((Join-Path $cloudFolder 'manifest.signed'), (Join-Path $env:LOCALAPPDATA 'SokoulServer\updates\tv\manifest.signed'))) {
    if (-not (Test-Path $published)) { continue }
    $text = [IO.File]::ReadAllText($published)
    $current = ($text.Substring($text.IndexOf("`n") + 1) | ConvertFrom-Json).versionCode
    if ($code -le $current) { throw "Version $version ($code) is not above the published one ($current): raise sokoul.version" }
}

# What goes to every device is tested first: a release once shipped the 4K regression the tests would have caught.
if (-not $SkipTests) {
    Write-Output "Testing before the release..."
    $tested = Invoke-Tool (Join-Path $root 'gradlew.bat') @('-p', $root, ':core:test', ':sources:test', ':app:test', '--console=plain', '-q')
    if ($tested[-1] -ne 0) { $tested | Select-Object -SkipLast 1 | Select-Object -Last 30; throw "Tests failed: nothing was built or published" }
}

Write-Output "Building Sokoul $version ($code)..."
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$env:SOKOUL_KEYS_FILE = $keysFile
$built = Invoke-Tool (Join-Path $root 'gradlew.bat') @('-p', $root, ':tv:assembleRelease', ':server:installDist', '--console=plain', '-q')
if ($built[-1] -ne 0) { $built | Select-Object -SkipLast 1 | Select-Object -Last 20; throw "The build failed: nothing was published" }
$apk = Join-Path $root 'build-output\tv\outputs\apk\release\tv-release.apk'

$server = Join-Path $root 'build-output\server\install\server\bin\server.bat'
$arguments = @('sign-update', '--app', 'tv', '--apk', $apk, '--version', $version, '--key', $updateKey)
if ($Notes) { $arguments += @('--notes', $Notes) }
if ($Optional) { $arguments += '--optional' }
$signed = Invoke-Tool $server $arguments
$signed | Select-Object -SkipLast 1 | Where-Object { $_ -notmatch 'SLF4J' }
if ($signed[-1] -ne 0) { throw "Signing failed ($($signed[-1])): nothing was published" }

# The same signed files go to the account cloud, where the devices are linked.
$serverFolder = Join-Path $env:LOCALAPPDATA 'SokoulServer\updates\tv'
if (Test-Path $cloudFolder) { Remove-Item $cloudFolder -Recurse -Force }
New-Item -ItemType Directory -Force $cloudFolder | Out-Null
Copy-Item (Join-Path $serverFolder 'manifest.signed') $cloudFolder
Copy-Item (Join-Path $serverFolder "sokoul-tv-$version.apk") $cloudFolder
Write-Output "Copied to cloud\updates\tv."

if ($NoDeploy) {
    Write-Output "Not deployed: run 'npm run deploy' in cloud\ to send it to the devices."
    return
}
Push-Location (Join-Path $root 'cloud')
try {
    $deployed = Invoke-Tool 'npm.cmd' @('run', 'deploy')
    $deployed | Select-Object -SkipLast 1 | Select-Object -Last 5
    if ($deployed[-1] -ne 0) { throw "The account cloud deploy failed: the devices do not see $version yet" }
} finally {
    Pop-Location
}
Write-Output "Sokoul $version is published. Devices install it at their next launch, or within 6 hours."
