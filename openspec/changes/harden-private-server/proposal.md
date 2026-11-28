# Proposal

## Why

Family and friends will reach Sokoul from outside the home (`sokoul.example`, Cloudflare Tunnel + Access). The
2026-11-26 audit (`docs/security/THREAT_MODEL.md`) found gaps that matter as soon as a second person has an account:
a member could make the server call addresses on the owner's home network (S1), stream capabilities land in the call
log (S2), the vault key sits in the data folder with the backups (S3), and remote video is relayed over Cloudflare's
network, which its terms reserve to paid products (S10). The old Docker backend is open on every interface (A1).

## What Changes

- **S1:** every outbound client that follows an address a user or a third party chose refuses private, loopback and
  link-local addresses at the socket, not only in DNS (OkHttp skips DNS for IP literals). The streaming sites use it.
- **S2:** `/api/stream/<id>/…` is written `/api/stream/***` in the call log.
- **S3:** `tools/server.ps1 move-key` moves the vault key out of the data folder and sets `vault.keyFile`;
  `export-key` copies it to a removable drive for recovery.
- **S10:** a new setting `remote.video` (default `false`). Through the tunnel, the routes that start a stream or carry
  its bytes answer `403 remote_video_off`; the web client explains it in French and English. At home nothing changes.
- **A1:** documented with the exact fix (firewall scope); applying it changes Windows security settings and needs the
  owner's yes.

## Out of scope

DPAPI for the key and encrypted backups (Phase 8 with restore), invite-to-e-mail binding and member management
(Phase 2), retiring `API/` (after its sports and relay routes are ported).
