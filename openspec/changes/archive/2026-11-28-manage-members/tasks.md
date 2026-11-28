# Tasks

- [x] Migration 5 (invite e-mail) — regression for opening an existing v4 file added to DatabaseTest.
- [x] Access e-mail from the verified JWT into a call attribute — updated AccessGateTest and added a full signed-JWT join test.
- [x] Invite bound to e-mail + mismatch refusal — AccountsTest covers match, mismatch, missing claim, local join and old invites. Local join and cancellation verified in Chrome.
- [x] Owner routes: list/revoke invites, list/remove members, `requireOwner()` — two-account permission and cascade test added. Owner listing, revocation and removal exercised in Chrome.
- [x] Passphrase change + revoke other sessions — SessionsTest covers current and old tokens, account isolation, rate limiting and in-flight relay cancellation. The two user actions and their session effects were verified in Chrome.
- [x] Web `#/account` sections (FR/EN) — screenshots at 1280 and 390 px, plus an invitation cancellation GIF, under `renders/phase-2-manage-members/`.
- [x] THREAT_MODEL S5, docs/server.md routes, REGRESSION_REPORT — updated. Independent review accepted the code.

Acceptance remains open for the owner-run `:server:test` and a live, signed-in Cloudflare Access join. The new
tests compiled with `:server:compileTestKotlin`. The deployed local sign-in page and remote redirect were checked
without using production credentials. `openspec validate manage-members --strict` passed.
