# Threat model — Sokoul private server

Status as of 2026-11-26. Each finding says how it is known: **code** (read in the source), **tested** (a test or a
live check proves it), **assumed** (not verified yet). Update a row when its status changes; never delete a row,
mark it fixed with the change that fixed it.

## What we protect

| Asset | Where it lives | Worst case |
| --- | --- | --- |
| Members' service keys (TMDB, Real-Debrid, IPTV logins…) | `Vault` rows in `sokoul-server.db`, sealed with `vault.key` | A member's paid accounts used or banned by someone else |
| Accounts and sessions | `users`, `sessions` tables (PBKDF2 hashes, SHA-256 token hashes) | Someone signs in as a member or as the owner |
| The owner's PC and home network | Windows host running the server, cloudflared and the old Docker backend | A member or a stranger reaches other machines or files at home |
| Watch history, profiles, PIN digests | `sync_items` per user and profile | Privacy of family members |
| Backups | `backups\*.sokbak`, sealed with `backup.key` (AES-256-GCM) | `backup.key` opens a backup, and a backup holds `vault.key`: the backup key is worth the vault key |
| Update signing key | `~/.sokoul-private/update-signing.p8`, owner's PC only | Someone signs an APK every device offers (still refused by Android unless it also has the APK certificate) |
| APK certificate | `~/.sokoul-private/release.keystore` | With the update key, a malicious update on every device |
| Remote access | Cloudflare tunnel `sokoul` + Access app (owner e-mail only) | Tunnel suspended (Cloudflare terms), domain lost (expires 2027-11-26) |

## Who we defend against

1. **A stranger on the Internet.** Sees only `sokoul.example` → Cloudflare Access login. No inbound port on the router (assumed: router not inspected).
2. **A member** (invited family or friend). Has a valid session; may be curious or careless (shares the invite, installs malware).
3. **A device on the same Wi-Fi** (guest network, a visitor's phone, an IoT device).
4. **A stolen or lost device** with a live session.
5. **Software on the PC itself** (anything running locally passes the network lock as loopback).
6. **A third-party site or API** returning hostile data (redirects to private addresses, huge payloads).

## Trust boundaries

```
Internet ──► Cloudflare Access (JWT, owner e-mail) ──► tunnel ──► 127.0.0.1:25570 Ktor server ──► vault / db
LAN (lan=true only) ───────────────────────────────────────────►        │
PC loopback (no Cf-* header) ─────────────────────────────────────►        └─► outbound: TMDB, RD, IPTV, sites…
Old backend API/ (Docker) 0.0.0.0:25565/25566/25569 ◄── LAN devices (TV app with access key)
```

The tunnel is transport, not authentication: Access proves the e-mail, the Sokoul session proves the account. Both
are checked independently (`AccessGate.kt`, `Sessions.kt`).

## Findings

| Id | Finding | Severity | Status | Fix |
| --- | --- | --- | --- | --- |
| S1 | IPTV/M3U/Xtream URL, key checks and subtitle fetches filter DNS answers only; a user-typed URL is not checked with `publicName`; no socket-address check. `defaultUpstreamHttp` and ffmpeg have no private-address guard. A member could make the server call a LAN address. | High | code (IP-literal case assumed) | **Fixed 2026-11-26** (`PublicSocketOnly` socket check in `onlyPublicInternet`, streaming sites on it; `HardeningTest`). Open: ffmpeg follows its own redirects |
| S2 | `/api/stream/<id>` (a bearer capability) is written to the call log at INFO. | Medium | code | **Fixed 2026-11-26** (`loggedPath` → `/api/stream/***`) |
| S3 | `vault.key` sits in the data folder next to the database and the backups; backups are plain SQLite copies. Anyone with the folder opens every member's keys. | High | code + live (`%LOCALAPPDATA%\SokoulServer`) | **Partly fixed 2026-11-26**: key moved to `%APPDATA%\SokoulServerKey` (`server.ps1 move-key`), `export-key` for an offline copy. Open: DPAPI, encrypted backups (Phase 8) |
| S4 | `lan=true` lets any private address through without a JWT; Tailscale (100.64/10) is refused although documented. | Medium | code | **Mitigated** (Phase 4): `lan.subnets` limits it to declared blocks, Tailscale only when added |
| S5 | Invites are not bound to an identity; only `/invites` checks the role; no member management, no "sign out everywhere", no password change. | Medium | code | Implemented in `manage-members`: signed Access e-mail checked on remote join, owner-only member management, password change and other-device revocation. Old unbound codes are restricted to direct loopback. Production acceptance remains pending. |
| S6 | `/link/start` has a global cap of 50 pending links and no per-caller limit: anyone past the lock can block TV linking. | Low | code | Phase 2 |
| S7 | Profiles and PINs are not enforced by the server; any device of an account reads every profile. | Low | code | Phase 2 |
| S8 | `/sports/*` used one server-wide access key to the old backend. | Closed | code | 2026-11-28: the sports stream routes and their shared key were removed; `/api/sports/scores` reads ESPN with no key. |
| S9 | No API version; server starts only at the owner's log-on (scheduled task ONLOGON). | Low | code | Phase 5 |
| S10 | Remote video is relayed through the Cloudflare tunnel (`StreamRelay`), which Cloudflare's Service-Specific Terms (CDN section, updated 2026-09-28) reserve to paid products. Risk: tunnel limited or suspended. | High (availability) | code | **Fixed 2026-11-26**: `remote.video=false` by default, `403 remote_video_off` through the tunnel, message in the web client. Local playback for phones at home: Phase 4 |
| A1 | The old backend `API/` runs in Docker **right now** with ports bound to `0.0.0.0` (25565, 25566, 25569, 8088): reachable by every device on the LAN. 41 npm vulnerabilities (5 critical), wide CORS, owner's Real-Debrid/Xtream keys served to every caller with the access key, a hard-coded JWT fallback secret in `API/Mainapi/utils/vipDonations.js:141`. | High | live (netstat 2026-11-26) + code | **Mitigated 2026-11-26**: block rule `SokoulLegacyLanOnly` (`tools/firewall-legacy-lan-only.ps1`) keeps ports 25565/25566/25569/8088 to 192.168.0.0/24; TV checked. 2026-11-28: `API/` removed from the repository and no app calls it any more. Open: stop the containers once every device runs 1.1.8 (owner's go-ahead) |
| A2 | Release APK signed with the debug key, `versionCode = 1`; no update channel. | Medium | code | Phase 8 |
| A3 | ~60 outside services, one HTTP client each, no circuit breaker, no kill switch, no licence register. | Medium | code | Phase 3 |
| A4 | Streaming sites and hosts in `sources/`, Torrentio/Comet, served to every account by the server. Rights not established. | High (legal) | code | **Mitigated 2026-11-26** (`provider-policy`): every site and the sports streams default to owner only; the owner opens or closes each in Sources › Web sources. Open: the apps still query sites directly |
| A5 | `cloudflareproxy/worker.js` is an open CORS proxy; not referenced by current code. | Low (not deployed, assumed) | code | **Removed 2026-11-28**: tested locally (open to any origin, forwarded injected headers, broke HLS); KissKH reaches its site through `CatalogueDns` instead. |
| O1 | No CI, no restore script, backups in the same folder as the key. | Medium | code | Phases 8–9 |

## Native server deployment

The Ktor server runs from the JVM distribution installed under `%LOCALAPPDATA%\SokoulServer\app`; its data, config and keys stay outside that app folder. Default bind is loopback; LAN mode binds `0.0.0.0` and must be protected by the configured network gate and Windows firewall. Native source adapters use the guarded HTTP client and ordinary system DNS.

## Key loans (2026-11-26)

A lent key is resolved on the server only (`Services.keyFor`); routes return names and services, never a value
or a hint. Risks accepted by design: the borrower's usage counts on the lender's quota or account (warning shown for
Real-Debrid and IPTV); members lend only while the owner allows it; the lender or the owner ends a loan at once.

## Updates and backups (2026-11-27)

- **Backup key = vault key.** A sealed backup contains the vault key, so `backup.key` must be guarded like
  `vault.key`. By default it sits beside `vault.key` in `%LOCALAPPDATA%\SokoulServer`, on the same disk as
  `backups\`: the seal protects the copies sent to `backup.copyTo` and the USB drive, not the live folder. The
  server warns at start when the backup key is in the data folder.
- **An update needs two keys.** The device offers only a manifest signed with the update key (ECDSA P-256, exact
  bytes), with a higher version code. Android then installs it only when the APK is signed with the certificate
  already on the device. `REQUEST_INSTALL_PACKAGES` lets the app hand a verified file to Android's installer, which
  still asks the person to confirm.
- **The update routes need a session.** No unauthenticated caller can download the APK.
- **The `Sokoul-Client` header** is stored per session only when it matches `^[A-Za-z0-9 ./()_-]{1,64}$`.
- **A restore** checks the seal, the database's integrity and the vault key before changing a file, undoes its moves
  on failure, and refuses a different vault key without `--with-key`.
- **The backup's time is not covered by the seal.** Someone with write access to `backups\` could rename an older
  backup as a newer one. This needs write access to the owner's folder, so it is accepted.

## Git history scan (2026-11-26)

92 commits scanned for assignments of keys, tokens, secrets and passwords (values never printed). Result:
`.env.example`/templates contain placeholders only; test files contain test fixtures; `RealDebridAuth.K_CLIENT_SECRET`
is a settings key name, not a secret. One real issue: the hard-coded JWT fallback in `vipDonations.js` (A1). No
`.env`, keystore, `local.properties` or `vault.key` is tracked (the old `API/Mainapi/.env` and `API/proxiesembed/.env`
stay on the owner's disk, git-ignored).

## Already in place (keep)

- Access JWT: RS256, JWKS by `kid`, `iss`, `aud`, `exp` with 60 s leeway (`AccessGate.kt:70-103`, `AccessGateTest`).
- Passwords PBKDF2-SHA256 310 000 iterations, constant-time compare, dummy hash for unknown names (`Secrets.kt`).
- Invites: ~58 bits, SHA-256 stored, 24 h, single use (`Accounts.kt:66-108`).
- Invitation e-mail is visible to the owner in pending invitations. The Access claim is read only from a verified JWT.
  Cloudflare policy is managed in the dashboard. Member removal cascades through sessions, credentials and sync, and
  closes the member's registered relay streams. Import from the host PC's local app database requires the owner role.
- Sessions: 32 random bytes, SHA-256 stored, 30-day sliding expiry, revocable (`Sessions.kt`).
- Vault: AES-256-GCM, associated data `userId|service`, wrapped data key, owner-only key file ACL (`Vault.kt`).
- Every query filtered by the session's user id; no BOLA found (audit 2026-11-26).
- Stream relay: signed per-session capabilities, private addresses refused at the socket (`StreamRelay.kt`).
- Strict CSP, `nosniff`, `X-Frame-Options: DENY`, path-traversal guard (`WebFiles.kt`).

## Catalogue DNS on the server (2026-11-27)

- On the owner's decision, the server resolves the catalogue hosts its ISP blocks (anime-sama, coflix, french-stream,
  kisskh) through DNS-over-HTTPS (1.1.1.1, 8.8.8.8 by IP) instead of the system resolver. Private or loopback answers
  are refused, and the public-internet client's socket guard (`PublicSocketOnly`) still applies. Legal exposure of
  using these sites is unchanged (A4).

## Framed KissKH player (2026-11-27)

- The web client frames one third-party page, `https://2ivdeo.buzz/kisskh/<id>`, for KissKH versions. `frame-src`
  allows that origin and YouTube's only; the iframe is sandboxed (`allow-scripts allow-same-origin
  allow-presentation`: no pop-ups, forms, top navigation or downloads) and gets `referrerpolicy="origin"`, so the
  player sees Sokoul's origin and nothing of the path.
- The player's `postMessage` events are read only when their source is that iframe's window and their origin is
  `https://2ivdeo.buzz`; only numbers (position, duration) and four event names are used. A hostile message can at most
  move the resume point of the episode being watched or skip to the next episode.
- The server builds the address from a fixed origin and the numeric episode id; it never fetches the page. A web
  client checks the origin again before framing. Residual risk: the operator's page itself (ads, trackers, its own
  cookies) runs in the viewer's browser, outside Sokoul's control. Owner only by default (A4).

## Account cloud web catalogue (web-online)

- Access protects the site and console at the host. The Worker verifies Access itself for browser session
  bootstrap, reusing a stored browser token only for the currently verified account. Device APIs remain behind the
  bearer gate. Confirm the host-wide Access rule and unauthenticated catalogue 401 after deployment.
- TMDB metadata uses a Worker secret passed in Authorization to a fixed provider host. Redirects are not followed; non-success responses (including redirects) are rejected.
  Shared cache entries may contain public metadata only. Free-text member searches bypass them.
- AniList and MangaDex are queried from fixed Worker hosts. Redirects are not followed; non-success responses are rejected, and response bodies are capped at 1 MB.
  AniList searches are not cached; non-search metadata is kept in a five-minute, size-bounded isolate cache. MangaDex
  chapter identifiers and page manifests are validated; image URLs are restricted to MangaDex hosts and image bytes
  load directly in the browser. The Worker does not proxy manga images or video.
- The account Worker serves catalogue metadata. The cloud site's playback actions lead to device or PC guidance.
