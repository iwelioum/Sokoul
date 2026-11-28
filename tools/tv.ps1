# Builds Sokoul with the private API keys and installs it on the Google TV (Chromecast HD), keeping its data.
# Default: the TV named in tools/device.ps1; pass another address (wireless-debugging port included) with -Device.
param([string]$Device = '')
if (!$Device) { $Device = & (Join-Path $PSScriptRoot 'device.ps1') tv; if (!$Device) { exit 1 } }
& (Join-Path $PSScriptRoot 'tablet.ps1') -Device $Device
exit $LASTEXITCODE
