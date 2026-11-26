# A1: the legacy backend's ports answer only the home network 192.168.0.0/24 (the TV). Block wins over allow.
# Undo: Remove-NetFirewallRule -Name SokoulLegacyLanOnly
$log = Join-Path $env:TEMP "sokoul-firewall.log"
try {
    Remove-NetFirewallRule -Name SokoulLegacyLanOnly -ErrorAction SilentlyContinue
    New-NetFirewallRule -Name SokoulLegacyLanOnly -DisplayName 'Sokoul legacy backend - home network only' `
        -Direction Inbound -Action Block -Protocol TCP -LocalPort 25565,25566,25569,8088 -Profile Any `
        -RemoteAddress '1.0.0.0-192.167.255.255','192.168.1.0-255.255.255.254','2000::/3','fc00::/7' `
        -ErrorAction Stop | Out-Null
    $r = Get-NetFirewallRule -Name SokoulLegacyLanOnly -ErrorAction Stop
    "OK $($r.DisplayName) enabled=$($r.Enabled) action=$($r.Action) ports=$(($r | Get-NetFirewallPortFilter).LocalPort -join ',') remote=$(($r | Get-NetFirewallAddressFilter).RemoteAddress -join ',')" | Tee-Object -FilePath $log
} catch { "ERROR $_" | Tee-Object -FilePath $log }
