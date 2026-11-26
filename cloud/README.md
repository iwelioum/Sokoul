# Sokoul account cloud

Accounts, devices, history, My List, profiles and keys on Cloudflare (Workers + D1, free plan), so every member
finds their account on each device, with the owner's PC on or off (`openspec/changes/cloud-accounts`).

Never here: video, Real-Debrid or IPTV calls, streaming sites. Video goes from each member's provider to their device.

## Doors

| Path | Lock | Used by |
| --- | --- | --- |
| `/` (the account console, `public/`) | Cloudflare Access | browsers: account, devices, keys (state only), history, members |
| `/web/*` | Cloudflare Access **and** the Worker's own check of the Access assertion | browsers: sign-in, the page that confirms a TV code |
| `/api/link/start`, `/api/link/poll` | none (a pending link gives nothing until confirmed) | a TV or tablet showing its code |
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

1. `cd cloud; npx wrangler login` (opens Cloudflare in the browser; turn on two-factor sign-in on that account first:
   whoever controls it can read the sealed keys).
2. `npx wrangler d1 create sokoul-accounts`, then copy the printed `database_id` into `wrangler.toml`.
3. `npx wrangler d1 migrations apply sokoul-accounts --remote`
4. In `wrangler.toml`: `ACCESS_TEAM_DOMAIN` (e.g. `<team>.cloudflareaccess.com`) and `ACCESS_AUD` (step 7);
   `npx wrangler secret put OWNER_EMAIL` with your e-mail (a secret, so it stays out of git).
5. `npx wrangler secret put VAULT_KEY` and paste 32 random bytes in base64 (`~/.sokoul-private/cloud-vault-key.txt`
   once made), e.g. from PowerShell:
   `[Convert]::ToBase64String((1..32 | % { [byte](Get-Random -Max 256) }))`. Keep a copy offline: without it the
   stored keys cannot be opened (everything else survives).
6. `npx wrangler deploy`, then in Workers › sokoul-cloud › Settings › Domains add `account.sokoul.example`.
7. Zero Trust › Access › Applications: add a self-hosted application on the whole host `account.sokoul.example`
   (console and `/web`) with the same e-mail rule as Sokoul; copy its audience tag into `ACCESS_AUD`, deploy again. Add a second application on
   `account.sokoul.example/api` and `/health` with a **Bypass** policy (the session token is their lock).
8. Open `https://account.sokoul.example/` once to check the sign-in (the console), then point the apps at
   `https://account.sokoul.example` (Settings › Account › server address) and link them by code.

## Inviting a friend

Owner: the console's Members section (or `POST /api/invites {"email": ...}`), and add the same e-mail to the Access
rule. The friend opens `https://account.sokoul.example/web/link?code=...` from their TV's QR code; their
account is created at that first sign-in.

## Trying the console locally (no Cloudflare account)

```
npx wrangler d1 migrations apply sokoul-accounts --local --persist-to .d1-local
npx wrangler dev --local --persist-to .d1-local --var VAULT_KEY:<32 bytes base64> --var OWNER_EMAIL:owner@example.com
```

Without Access in front, `/web/session` answers 503; a test session row in the local D1 stands in for the sign-in.
The catalogue (search, posters, playback) stays on the PC server and the apps: the console never shows it.

## Limits (free plan, read 2026-11-26)

100 000 requests and 100 000 D1 row writes per day, 500 MB per database. Far above ten people. If a limit is hit,
the apps keep playing and sync after midnight UTC.
