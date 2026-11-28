# Sokoul account cloud

Accounts, devices, history, My List, profiles, sealed keys and the web catalogue on Cloudflare
(Workers + D1, free plan), with the owner's PC on or off (`cloud-accounts` and `web-online`).

Never here: video, Real-Debrid or IPTV calls, streaming sites. Video goes from each member's provider to their device.

## Doors

| Path | Lock | Used by |
| --- | --- | --- |
| `/` (the site from `web/`) | Cloudflare Access | browsers: browse, search, titles, seasons, anime, manga, sagas, calendars, history, My List |
| `/console/` (from `public/`) | Cloudflare Access | browsers: account, devices, keys (state only), history, members |
| `/web/*` | Cloudflare Access **and** the Worker's own check of the Access assertion | browsers: sign-in, the page that confirms a TV code |
| `/api/link/start`, `/api/link/poll` | none (a pending link gives nothing until confirmed) | a TV or tablet showing its code |
| `GET /api/sports/scores` | bearer session token | the website's TV page: Ligue 1 and Ligue 2 fixtures from OpenFootball (CC0, cached 1 h), three days back to two weeks ahead, same shape as the home server's reply |
| `POST /api/party/create`, `/api/party/join` | bearer session token | the apps' watch party: a room in the `Parties` Durable Object, same events as the home server's (docs/server.md, Watch party) |
| `GET /api/party/<id>/socket` | the room token (`Sokoul-Party-Token`), given only by the two routes above | the room's WebSocket |
| `/api/*` (rest) | bearer session token (SHA-256 stored, 90 days sliding, revocable) | apps and browsers; `GET /api/keys` (values) answers linked devices only, a browser sees `/api/keys/state` |
| `/health` | none | the apps' "is this a Sokoul server" check |

## Tests (no Cloudflare account needed)

```
cd cloud
npm install
npm test
```

They run inside the Workers runtime with a local D1 and test-only values.

## Putting it online (owner, once; nothing here is done without the owner)

The tracked `wrangler.toml` holds placeholders (hostname, Access team and audience, D1 id) and serves the tests.
The real values live in `wrangler.private.toml`, a copy of it that git ignores; `npm run deploy` and the `--remote`
commands below use it (`--config wrangler.private.toml`).

1. `cd cloud; npx wrangler login` (opens Cloudflare in the browser; turn on two-factor sign-in on that account first:
   whoever controls it can read the sealed keys).
2. `npx wrangler d1 create sokoul-accounts`, then copy the printed `database_id` into `wrangler.private.toml`.
3. `npx wrangler d1 migrations apply sokoul-accounts --remote --config wrangler.private.toml`
4. In `wrangler.private.toml`: the route's hostname, `ACCESS_TEAM_DOMAIN` (e.g. `<team>.cloudflareaccess.com`) and `ACCESS_AUD` (step 7);
   `npx wrangler secret put OWNER_EMAIL` with your e-mail (a secret, so it stays out of git).
5. `npx wrangler secret put VAULT_KEY` and paste 32 random bytes in base64 (`~/.sokoul-private/cloud-vault-key.txt`
   once made), e.g. from PowerShell:
   `[Convert]::ToBase64String((1..32 | % { [byte](Get-Random -Max 256) }))`. Keep a copy offline: without it the
   stored keys cannot be opened (everything else survives).
6. Set `TMDB_KEY` with `npx wrangler secret put TMDB_KEY`. Use the [TMDB API Read Access Token](https://developer.themoviedb.org/docs/authentication-application)
   from the account's API settings. `npm run deploy` assembles the site and deploys the Worker. In Workers › sokoul-cloud ›
   Settings › Domains verify `account.sokoul.example`.
7. Zero Trust › Access › Applications: add a self-hosted application on the whole host `account.sokoul.example`
   (console and `/web`) with the same e-mail rule as Sokoul; copy its audience tag into `ACCESS_AUD`, deploy again. Add a second application on
   `account.sokoul.example/api` and `/health` with a **Bypass** policy (the session token is their lock).
8. Open `https://account.sokoul.example/` to check the catalogue and `/console/` for the account, then point the apps at
   `https://account.sokoul.example` (Settings › Account › server address) and link them by code.

## Inviting a friend

Owner: the console's Members section (or `POST /api/invites {"email": ...}`), and add the same e-mail to the Access
rule. The friend opens `https://account.sokoul.example/web/link?code=...` from their TV's QR code; their
account is created at that first sign-in.

## Trying the console locally (no Cloudflare account)

```
npx wrangler d1 migrations apply sokoul-accounts --local --persist-to .d1-local
npm run dev -- --local --persist-to .d1-local
```

For local experiments, use a private ignored `.dev.vars` with test-only values. Without an Access assertion,
`/web/session` refuses sign-in. The Worker tests use a generated Access signing key and fixture TMDB answers.
After production deploy, check the Access challenge for the root, console and assets, a 401 for unauthenticated
`/api/catalog/` requests, then browse as a real member with the PC server stopped.

## Limits (free plan, read 2026-11-26)

100 000 requests and 100 000 D1 row writes per day, 500 MB per database. Far above ten people. If a limit is hit,
the apps keep playing and sync after midnight UTC. The watch party uses one SQLite-backed Durable Object (free plan);
its rooms live in memory, so a room nobody has joined for a while may be gone after the object sleeps.

TMDB public metadata may use the edge cache; requests fall back to TMDB if Cache API is unavailable. Member search
text is excluded from its shared cache. AniList non-search queries use a five-minute bounded isolate cache and
in-flight coalescing; search requests are not cached. MangaDex chapter and page manifests are fetched on demand;
the Worker returns validated page URLs while image bytes are fetched directly by the browser from MangaDex. Manga
work and reader screens credit MangaDex and scanlation groups; the owner applies group removal requests through the
public `MANGADEX_BLOCKED_GROUPS` UUID list in `wrangler.toml`.
