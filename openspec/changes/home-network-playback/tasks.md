# Tasks

- [x] `Cidr` and `lan.subnets` in the network lock — check: HardeningTest `declared subnets are the only home network`
- [x] `lan.url` / home address in the `remote_video_off` refusal, shown by the web client — check: HardeningTest
- [x] `tools/firewall-home-lan.ps1` (not run: owner decision)
- [x] NETWORK_ARCHITECTURE.md and COMPATIBILITY_MATRIX.md
- [ ] Owner turns `lan` on; phone at home plays a title (screen check)
  - 2026-11-26, owner-approved: `lan=true`, `lan.subnets=192.168.0.0/24` in server.properties; home Wi-Fi set to
    Private; firewall rule SokoulHomeLan (25570, 192.168.0.0/24, Private); server restarted by keep-alive. The TV
    (192.168.0.21) gets `200` from http://192.168.0.30:25570/health. Left: a phone playing a title at home.
