# Tasks

1. [x] Read the D1 free limits and the Workers limits pages; record the numbers in design.md.
2. [x] `cloud/` Worker: Access JWT check, device link + tokens, `/api/sync` port, `/api/keys`, owner routes — check:
       `cd cloud; npm test` (12 tests in the Workers runtime; a broken merge rule makes them fail).
3. [x] App: same API as the PC server (link by code, `/api/sync`, sessions), so pointing it at the cloud is the
       server address; keys follow the account (`CloudKeys`, typed keys only, never built-in) — check: CloudKeysTest.
4. [x] Web: account console served by the Worker (`cloud/public/`): name, devices + link by code, keys (state only:
       values reach linked devices only, `device_only`), history and My List, members and invites — check: npm test
       (13), screen check on `wrangler dev` 2026-11-26. The catalogue stays on the PC server.
5. [x] `tools/export-cloud.py` migration (PC db read-only → SQL for `wrangler d1 execute`) — check: applied to a
       local D1, owner + resume imported.
6. [x] Owner: `wrangler login`, create D1, deploy, add the hostname to Access (asked first) — done 2026-11-26:
       `account.sokoul.example` (custom domain only, no workers.dev), Access app "Sokoul" covers the host, app
       "Sokoul compte - appareils" bypasses `/api` and `/health`; PC history imported. Checked: `/` and `/web/*`
       redirect to Access, `/api/keys` 401 without token, console signed in as owner with the imported history.
7. [ ] Screen checks: PC off, sign in on the TV and the tablet, history shows; JUDGE review.
       Done 2026-11-26: TV (Google TV Streamer) and tablet (SM-T733) pointed at the cloud and linked by code from the
       console; both list the three devices; account holds 109 resume points and 3 My List rows. Fixed on the way:
       `/api/sessions` now `{sessions: [...]}` and the name never null (the apps read the PC server's shapes).
       Left: a check with the PC switched off, the JUDGE review.
8. [x] Follow-ups (2026-11-26): the apps' account copy names both the online account and the home PC; the cloud
       says `passwords: false` in `/health` and the apps hide name + passphrase sign-in there (AccountTest); the
       cloud has the streaming-site policy (`0002_provider_policy`, `/api/providers/allowed`, owner `PUT
       /api/providers/{id}`, console "Sites pour les membres"; default owner only, as on the PC) — npm test 14.
       New build installed on the TV and the tablet with `install -r`: both start, no crash.
