# Tasks

## Phase 0 — baseline
- [x] Back up the server database (`tools/server.ps1 backup`) — check: file in `%LOCALAPPDATA%\SokoulServer\backups`
- [x] Server tests baseline — check: `gradlew :server:test` = 108 tests, 1 baseline failure (`docs/quality/REGRESSION_REPORT.md`)
- [x] Git history secret scan (values redacted) — check: `docs/security/THREAT_MODEL.md` § Git history scan
- [x] `docs/security/THREAT_MODEL.md`, `docs/providers/API_INVENTORY.md`, `docs/quality/REGRESSION_REPORT.md`
- [x] Archive `catalog-reliability`, `interface-languages` — check: `openspec/changes/archive/`
- [x] `AGENTS.md`, `CLAUDE.md`, `.claude/agents/*.md`

## Phase 1 — critical fixes
- [x] S1 socket-level guard + sites on the public-only client — check: `HardeningTest` (3 tests)
- [x] S2 masked stream paths in the call log — check: `HardeningTest.stream paths are masked`
- [x] S10 `remote.video` + `403 remote_video_off` + web message — check: `HardeningTest` (4 tests)
- [x] S3 `move-key` / `export-key`; key moved on the owner's PC — check: restart 2026-11-26 16:11, log shows the new key file, Sources lists the 10 keys
- [x] S3 old key file deleted after a byte-for-byte match with the new one
- [ ] S3 export the key to a removable drive (owner: `.\tools\server.ps1 export-key -To <drive>`)
- [x] A1 block rule `SokoulLegacyLanOnly` (ports 25565/25566/25569/8088, everything but 192.168.0.0/24): the allow rules are "defer to user" and refuse an address condition; applied by the owner 2026-11-26; check: from the Google TV (192.168.0.23) ports 25565/25566/25569 still answer
- [x] Live check 2026-11-26: through `sokoul.example`, `/api/play/start` and `/api/stream/…` answer `403 remote_video_off`, `/api/catalog/home` reaches the session lock; on 127.0.0.1 the stream route is not refused
- [ ] Screen check of the message on a signed-in remote session (needs the owner's sign-in)
