# Phase 4: lets phones and TVs at home reach the Sokoul server (port 25570) from 192.168.0.0/24 only.
# Run once, elevated, after setting lan=true and lan.subnets=192.168.0.0/24 in server.properties.
# Undo: Remove-NetFirewallRule -Name SokoulHomeLan
$log = Join-Path $env:TEMP "sokoul-firewall.log"
try {
    Remove-NetFirewallRule -Name SokoulHomeLan -ErrorAction SilentlyContinue
    New-NetFirewallRule -Name SokoulHomeLan -DisplayName 'Sokoul server - home network only' `
        -Direction Inbound -Action Allow -Protocol TCP -LocalPort 25570 -Profile Private `
        -RemoteAddress '192.168.0.0/24' -ErrorAction Stop | Out-Null
    $r = Get-NetFirewallRule -Name SokoulHomeLan -ErrorAction Stop
    "OK $($r.DisplayName) enabled=$($r.Enabled) action=$($r.Action) profile=$($r.Profile) remote=$(($r | Get-NetFirewallAddressFilter).RemoteAddress -join ',')" | Tee-Object -FilePath $log
} catch { "ERROR $_" | Tee-Object -FilePath $log }
