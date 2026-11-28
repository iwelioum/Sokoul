# Home-network playback (Phase 4)

## Why

Video does not go through the Cloudflare tunnel (THREAT_MODEL S10). Phones and TVs at home need a direct way in, and
`lan=true` used to accept every private range (S4), Tailscale's 100.64.0.0/10 included only by accident of config.

## What changes

- `lan.subnets`: with `lan=true`, only the declared blocks pass the network lock without Access. Empty keeps the old
  rule (every private range) so an existing install does not break.
- `lan.url` (or this PC's own address in those blocks): the refusal of remote video names the address to open at home.
- `tools/firewall-home-lan.ps1`: an inbound rule for port 25570 from 192.168.0.0/24, Private profile only.
- Docs: `docs/infrastructure/NETWORK_ARCHITECTURE.md`, `docs/quality/COMPATIBILITY_MATRIX.md`.

## Decided, not built

- Native apps never embed a Cloudflare token: away from home they are not offered; the web client is.
- Key loans stay server-side: an app would have to receive the lent key itself, which breaks "the borrower never
  sees it". The apps use the device's own keys.

## Owner decision

Turning `lan` on exposes the server to the home network. It stays off until the owner sets it.
