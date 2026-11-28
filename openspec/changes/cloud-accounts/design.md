# Design

## Pieces

| Piece | Where | Notes |
| --- | --- | --- |
| `cloud/` Worker (TypeScript) | Cloudflare Workers, free | routes below, no npm runtime dependency |
| D1 database `sokoul-accounts` | Cloudflare | users, devices, invites, link codes, sync tables, cursors, key blobs |
| Access application | Zero Trust | same e-mail rule as sokoul.example; `/device/*` bypassed and guarded by device tokens |

## Routes (same shapes as the PC server where they exist)

- Web (Access JWT, verified against the team's JWKS: `iss`, `aud`, `exp`): `GET /api/me`, invites and members
  (owner), devices list/revoke, `POST /api/link/confirm`.
- Apps: `POST /device/link/start`, `POST /device/link/poll` → device token once confirmed on the web.
- Both: `GET/POST /api/sync` (the existing `SyncChange` format and cursors), `GET/PUT /api/keys` (one opaque blob per
  user, max 64 KB, with a version for concurrent writes).

## Keys

Owner decision 2026-11-26: keys follow the account with nothing more to type. The Worker seals each key with
AES-256-GCM under `VAULT_KEY` (a Worker secret, 32 random bytes, set with `wrangler secret put`, never in the repo),
additional data `userId|service`, as the PC vault does. `GET /api/keys` answers only to the user's own Access session
or device token; a revoked device loses it at once. The owner protects the Cloudflare account with two-factor
sign-in: control of that account could read `VAULT_KEY`.

## Limits and failure

10 ms CPU per request: only SHA-256 and JWT signature checks run in the Worker (WebCrypto). D1 free caps (read 2026-11-26 on
developers.cloudflare.com/d1/platform/pricing and /limits): 5 million rows read and 100 000 rows written per day,
500 MB per database, 5 GB per account, 50 queries per invocation; Workers: 100 000 requests per day, 50
subrequests, secrets and WebCrypto (AES-GCM, SHA-256, RSASSA-PKCS1-v1_5) available. For under 10 people this is
far above need: the apps batch sync changes and back off on 429/5xx;
playback never depends on the cloud.

## Migration

A one-off `tools/export-cloud.ps1` reads `sokoul.db` (users by e-mail, profiles, sync tables) into a SQL file the owner
imports with `wrangler d1 execute`. Server vault keys are not exported: each user seals their own keys from a device.
