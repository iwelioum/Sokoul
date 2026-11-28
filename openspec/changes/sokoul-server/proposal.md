# Proposal

## Why

Sokoul's server side (`API/`: Mainapi in Node with Express + Fastify, MySQL, Redis; watchpartyAPI; proxiesembed in
Python) is a fork of an upstream project, as are the extraction runtime (`extraction/`), its bridge in `extractor/` and
seven Kotlin files (`docs/third-party/README.md`). The owner wants an architecture that is Sokoul's own, clean and
self-contained, and more robust than what it replaces.

The fork also does not fit how Sokoul is used:
- **Too much:** comments, likes, wishboard, top 10, shared lists, link submissions, VIP access keys and three payment
  gateways. Sokoul has no community features and no payments.
- **Too little:** the apps call none of its account, profile, sync or TV-link routes, so profiles and progress stay on
  each device (audit P0).
- **Unsafe to expose:** 41 vulnerable dependencies (5 critical), JWTs that never expire, Google/Discord tokens accepted
  without an audience check, and the owner's own Real-Debrid / Xtream / debrid keys served to every caller.
- **Not private:** the owner's IPTV subscription allows one connection at a time and his keys are personal, yet the
  instance has no lock in front of it.

## What Changes

A new server, written from requirements (not ported line by line), replaces everything under `API/`:

- **One process, one language:** a Kotlin (Ktor) server in a new `server/` module. It reuses Sokoul's own `core`,
  `parser` and a new shared `sources` module (the scrapers and extractors the apps already run), so one implementation
  serves the PC, the TV and the web.
- **One data file:** SQLite instead of MySQL + Redis. A private instance has one to a few users; SQLite with WAL is
  enough, needs no service, and backs up as one file.
- **Private by construction:** the server listens on localhost only. It is reached through Cloudflare Tunnel with
  Cloudflare Access (owner's e-mail, one-time code), or on the LAN. Every API call also needs a Sokoul session.
- **Accounts and devices:** one owner account (others only if the owner invites them). Devices link by code or QR from
  a signed-in phone or computer. Sessions expire and can be revoked one by one.
- **Profiles and sync:** profiles, resume points, history, My List and alerts sync across PC, TV, tablet and web.
- **Credentials vault, per user:** each user stores their own keys (TMDB, Real-Debrid, IPTV, OpenSubtitles…). They are
  validated against the real service before saving, encrypted at rest, never sent back in clear and never shared
  between users. No server-wide keys.
- **One IPTV connection at a time:** the server leases the IPTV account to one stream; a second device is told plainly
  and can take over.
- **Sources and extraction:** own Kotlin implementations of the web sources and the eleven embed hosts, with recorded
  fixtures as tests. QuickJS (Apache 2.0) stays only where a host's player must run as JavaScript.
- **Media relay:** short-lived signed URLs; HLS remux of MKV/AC3 sources with ffmpeg for Safari (iPhone, iMac).
- **Watch party:** over the server's WebSocket, with Sokoul's own sync engine.
- **Apps:** a "Compte Sokoul" sign-in and the "API et sources" settings page with tutorials (with `settings-redesign`).
- **BREAKING:** `API/` is removed at the end. Its MySQL data (accounts, history) is not migrated: Sokoul never used it.
  The apps' local data (`sokoul.db`) is uploaded to the new account on first sign-in.

## Capabilities

### New Capabilities
- `private-instance`: access lock, sessions, device linking.
- `credentials-vault`: per-user encrypted keys, validation, tutorials.
- `account-sync`: profiles, progress, lists and alerts across devices.
- `stream-sources`: own source and host extraction, media relay, IPTV lease.

### Out of scope
- The web client (PWA for iPhone and iMac): a separate change once the server exists.
- Public sign-up, payments, community features.

## Impact

- New modules `server/` and `sources/`; `extractor/` and `extraction/` shrink to what still needs QuickJS, rewritten.
- `app/` and `tv/`: new account client, settings page, sources moved to `sources/`.
- `API/` and `docs/third-party` licence notice removed in the last lot.
