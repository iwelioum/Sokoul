# Prints the adb address of one of the owner's devices (tv, tablet, formuler), kept out of the repository:
# $env:SOKOUL_<NAME>, else the line "<name>=<address>" in ~/.sokoul-private/devices.properties. Prints nothing if unset.
param([Parameter(Mandatory)][string]$Name)
$value = [Environment]::GetEnvironmentVariable('SOKOUL_' + $Name.ToUpper())
$file = Join-Path $HOME '.sokoul-private\devices.properties'
if (!$value -and (Test-Path $file)) {
    $line = Get-Content $file | Where-Object { $_ -match "^\s*$Name\s*=" } | Select-Object -First 1
    if ($line) { $value = ($line -split '=', 2)[1].Trim() }
}
if (!$value) { [Console]::Error.WriteLine("No address for '$Name': pass -Device, set SOKOUL_$($Name.ToUpper()) or add '$Name=<address>' to $file") }
$value
