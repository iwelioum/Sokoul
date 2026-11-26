# Network architecture

State on 2026-11-26. "Checked" means seen working on this date; everything else is what the code does.

## Ways in

| Path | Who | Lock | Video |
| --- | --- | --- | --- |
| `http://127.0.0.1:25570` on the server PC | the owner | session | yes |
| `https://sokoul.example` (Cloudflare Tunnel, `cloudflared` on loopback) | e-mails on the Access rule | Access JWT + session | **no** (`remote_video_off`, THREAT_MODEL S10) — checked |
| `http://192.168.0.x:25570` at home | devices in `lan.subnets` | session (no Access) | yes — **off today**: `bind` is 127.0.0.1 |
| `https://account.sokoul.example` (Cloudflare Worker + D1, `cloud/`) — deployed 2026-11-26, checked | Access e-mails (console, `/web`); linked devices (bearer token on `/api`) | Access JWT checked by the Worker + session | **never** (accounts, sync and sealed keys only) |
| Legacy backend 25565 / 25566 / 25569 / 8088 | the TV at home | firewall rule `SokoulLegacyLanOnly` (192.168.0.0/24) | yes — checked from the TV |

## Turning home playback on (owner)

1. In `%LOCALAPPDATA%\SokoulServer\server.properties`: `lan=true`, `lan.subnets=192.168.0.0/24`
   (add `100.64.0.0/10` only if Tailscale is installed and wanted).
2. Elevated: `powershell -ExecutionPolicy Bypass -File tools\firewall-home-lan.ps1` (port 25570, Private profile,
   192.168.0.0/24 only). Undo: `Remove-NetFirewallRule -Name SokoulHomeLan`.
3. Restart the server. The start line then says `private LAN only`; the remote-video refusal names the home address.

The Wi-Fi profile in Windows must be "Private" for the rule to apply. Plain HTTP at home: anyone on the home Wi-Fi
can read the traffic, so a guest Wi-Fi should not share 192.168.0.0/24.

## Native apps away from home

Not offered. Reaching the server through Access would mean a Cloudflare service token inside the app, which anyone
with the APK could extract. Away from home, members use the web client. Revisit with a per-device Access service
token only if the owner wants it (one token per device, revocable in Zero Trust).

## Keys

The server keeps each account's keys in its vault and uses them itself; a lent key never leaves the server. The apps
use the keys typed on the device. So a key loan helps on the web client only.
