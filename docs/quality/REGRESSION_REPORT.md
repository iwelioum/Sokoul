# Regression report

One section per phase of the private-infrastructure plan, newest first. Each records what was run, on which commit,
and the result. A failure that existed before a change is listed as "baseline", never hidden.

## Phase 8, updates and recovery — 2026-11-27

Change: `openspec/changes/updates-and-recovery`.

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 163 tests, **0 failures** (155 before). New: BackupTest (5), UpdatesTest (4). After the JUDGE fixes. |
| App | `gradlew :app:test` | 691 tests, 3 skipped, **0 failures** (688 before). New: UpdaterTest (3). |
| Backup end to end | built server, separate data folder | `server backup` then `server restore`: database restored, previous one kept aside. A changed byte: `wrong_key_or_changed`, nothing touched. |
| APK | `apksigner verify`, `aapt2 dump badging` | 1.1.0 (10100), v2 and v3 signatures, same certificate as the installed apps. |
| Translations | `tools/i18n-extract.py`, `i18n-check.py` | 16 new texts in 7 languages. |

Not checked yet (done with the installs at the end):
- an update installed on the TV and the tablet through Android's installer;
- the daily backup on the live server;
- `server.ps1 restore` with the scheduled task.

## Phase 6, providers in the control centre — 2026-11-27

- **Server:** `:server:test` ran 155 tests, 0 failures (150 at Phase 6). New: ProviderControlTest. `ProviderPolicyTest`
  now expects a licensed service to accept `off` (the kill switch) and refuse `owner`.
- **Web:** `#/admin` › Fournisseurs checked in Chrome on `web/dev/mock-server.mjs` at 1280 px: states, 24 h use,
  "non compté" for IPTV, cutting TMDB then "Rétablir", the log line "Service · TMDB : coupé".
- Not checked: the real server (installed at the end), 390 px.

## Phase 7, settings redesign — 2026-11-27

Change: `openspec/changes/settings-redesign`.

| Suite | Command | Result |
| --- | --- | --- |
| App | `gradlew :app:test` | 688 tests, 3 skipped, **0 failures**; 677 at Phase 5. New: `SettingsComponentsTest` (reorderable list), search cases, the Live TV page, the Langues audio sub-page, the source rows, the confirmation sheet. |
| Translations | `TranslationsTest`, `tools/i18n-check.py` | Passed. The 40 new Settings texts are translated in 7 languages, and 6 stale keys were removed. 230 older texts per language are still missing (baseline, outside this change). |
| Google TV | `install -r`, remote, `dumpsys gfxinfo` | Settings walk: **79 % janky frames before, 9 % after**. The full-screen radial light was redrawn at every frame; it is now cached as a small image. Motion recorded on screen. |
| Tablet | `install -r`, touch, upright | Nothing lit on any page, Back through search results and sub-pages, the reorder arrows, the confirmation sheet cancelled by a tap outside. |

Not checked: the PC app by hand (its tests only), tablet held sideways after these changes, reduced motion on a
device (the switch is a system setting, not changed during the checks).

## Phase 6, control centre — 2026-11-26

Change: `openspec/changes/control-centre`.

- **Server tests:** `:server:test` ran 150 tests with 0 failures; 143 before this change. The 7 new tests are in
  AdminTest:
  - a member gets 403 on all four `/api/admin/*` routes;
  - the emergency cut answers 503 through the tunnel, cannot be lifted from there, works at home, and survives a
    restart;
  - revoke-all keeps only the caller's session and voids TV links that are confirmed but not yet picked up;
  - the log holds ids and never an e-mail;
  - domain alerts at 31, 30, 20 and 0 days and after expiry, and clearing the date;
  - the backup date is read from the file name;
  - one brute-forced name counts as one locked sign-in.
- **Web:** checked in Chrome at 1280 px against `web/dev/mock-server.mjs` only:
  - alerts, status, members, domain, backups and the log;
  - cutting and reopening remote access;
  - "Déconnecter tous les appareils", whose message stays after the reload;
  - the owner-only entry in Réglages.

  The check at 390 px is not done: Chrome would not shrink its window. The mock does not store the domain date and
  signs nobody out, so the real server check is in task 4.
- **JUDGE review:** no critical or high findings. Both medium findings are handled:
  - the web client now says "Sokoul est fermé à distance" for `remote_off`, and an owner away from home gets a
    stronger confirmation;
  - streams already running are not cut, and the spec now says so.

  All low findings are fixed: local time zone, past and plural day texts, counting sign-in names only, backup date,
  a synchronized switch, and device links voided by revoke-all.

## Phase 5, resilience — 2026-11-26

`openspec/changes/resilience`: the web drops failed rows quietly, `/health` checks the database (503 `degraded`),
the owner gets `GET /api/health`, there is a `Sokoul-Api` version handshake (426 `client_too_old`), and
`tools/autostart.ps1` (owner, admin) runs a keep-alive loop.

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 143 tests, **0 failures**. The Phase 0 baseline `CatalogTest:86` is fixed: its test expected no TMDB call for the plan, but the sagas row asks for the collections' backdrops. The test now checks that the plan loads no row. |
| Core | `gradlew :core:test` | 115 tests, 0 failures |
| App | `gradlew :app:test` | 677 tests, 3 skipped, 0 failures (AccountTest: header sent, 426 explained, degraded server accepted) |
| Cloud | `cd cloud; npm test` | 42 tests, 0 failures (D1 down gives 503, version handshake) |
| Web | Chrome + `web/dev/mock-server.mjs` | One failing row: it disappears, and no error text shows. `MOCK_ROWS_FAIL=1`: one message with Retry. Checked through the DOM, because Chrome screenshots timed out. |
| Review | JUDGE | Fixed after review: a database-down test on both servers, the version check moved after the network lock, no blank page, the header on the cloud's 500 answers, the spec narrowed to the home pages, and a keep-alive loop instead of Task Scheduler's restart. |

Not checked: `tools/autostart.ps1` on this PC (the owner runs it as administrator), or a real crash restart.

## Web online, Lot 2 — 2026-11-26

Anime and manga metadata, MangaDex chapter references, scanlation credits/removal list, curated sagas and calendars.
No video or image bytes pass through the Worker.

| Check | Result |
| --- | --- |
| `gradlew :server:exportPlans :server:test --tests com.sokoul.server.PlanExportTest --console=plain` | 3 tests passed; `plans.json` and both saga datasets regenerated from app sources. |
| `npm run site`; `npm test` in `cloud/` | Site assembled; 39 Worker tests passed. Includes AniList query shape/type, provider failure, MangaDex UUID/host/multi-group removal, and saga subrequest-budget checks. |
| `openspec validate web-online --strict`; CRLF-aware `git diff --check` | Passed. |
| Chrome with local Wrangler, D1 and fixture provider answers | Anime, manga, chapter reader, airing calendar, curated saga, existing search/title/season/console journeys passed. These journeys used fixtures, not real catalog data. |
| Live source smoke test | The bundled `Animation` implementation returned 24 typed anime items and 24 typed manga items from AniList. A direct MangaDex title search returned its expected response shape. No titles or credentials were logged. |
| Live source through `wrangler dev --local` | Signed-in anime and manga routes returned valid typed catalogue items from live AniList. JUDGE isolated and fixed Workerd fetch receiver and redirect mode incompatibilities. |
| Production | Not deployed. TMDB secret/production browse, authenticated production check, Access cache behavior and PC-off acceptance remain open. |

The AniList non-complementary-service question is added to `docs/providers/PROVIDER_COMPLIANCE.md` for owner/legal review.
MangaDex group removal requests can be applied with `MANGADEX_BLOCKED_GROUPS`; the owner must deploy the new list.

## Web online, Lot 1 — 2026-11-26

| Check | Result |
| --- | --- |
| `gradlew :server:test --tests com.sokoul.server.PlanExportTest --console=plain` | 2 tests passed (Gradle up-to-date on this continuation). |
| `npm test` in `cloud/` | 30 Worker tests passed with local D1, generated Access assertions and fixture TMDB answers. |
| `npm run site` and Wrangler `deploy --dry-run` | Passed. The package includes the web shell and separate console. |
| Chrome and local Wrangler at 1280 and 390 px | Home, synchronized resume, title, collection, season, search, account, console and Access identity switch passed. No requests to the home PC or film playback routes. Captures in `renders/web-online/`. |
| Deployed hostname, signed out | Root, console path and JS asset path redirected to Access. The unauthenticated catalogue path gave 401. The new release was not deployed. |
| Independent review | JUDGE reviewed the session and asset boundaries. Automatic token removal clears the stale view without ending Cloudflare Access in other tabs. |

Owner deployment and an authenticated production check with the home server stopped remain open. Production
edge caching behind Access remains unverified. Chrome used film and TV metadata fixtures; those checks do not
substitute for a live TMDB call. The apps on TV and tablet were not tested with the PC powered off.

## Account cloud deployed, devices linked — 2026-11-26

| Suite | Result |
| --- | --- |
| `gradlew :app:test` | 676 tests, 0 failures (AccountTest: the cloud hides name sign-in) |
| `gradlew :server:test` | 137 tests, 1 failure = the Phase 0 baseline (`CatalogTest:86`) |
| `cd cloud; npm test` | 14 tests, 0 failures (site policy: member refused, owner opens, off) |
| Devices | TV and tablet linked to `account.sokoul.example`; update installed with `install -r`; no crash |

Not checked: the TV and tablet with the PC switched off.

## Cloud accounts and keyless build — 2026-11-26

Account cloud (`cloud/`, not deployed), app `CloudKeys`, account console, `tools/export-cloud.py`,
`tools/build-friend.ps1` (`SOKOUL_NO_KEYS=1`).

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 137 tests, **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |
| App | `gradlew :app:test` | 675 tests, 0 failures (incl. `CloudKeysTest`, `SourceAccessTest`) |
| TV | `gradlew :tv:compileReleaseKotlin` + `assembleRelease` | ok |
| Cloud | `cd cloud; npm test` (Workers runtime, local D1) | 13 tests, 0 failures |
| Keyless APK | `tools/build-friend.ps1` | 0 entries in `DesktopKeys`; none of the 13 owner keys in the APK's bytes. The same check finds 12 of 13 in the owner's installed TV APK (the 13th is not embedded by the TV build), so it does detect keys |
| Console | `wrangler dev --local`, Chrome | sections render; a browser session gets `403 device_only` on key values; `/web/session` without Access answers 503 |

Not checked: the deployed Worker, Access in front of it, a real member, the app linked to the cloud on the TV.

## Phase 4 — 2026-11-26

Home network: `lan.subnets`, home address in the remote-video refusal, firewall script (not run).

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 137 tests, **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |
| Web | `node --check` on `ui.js`, `i18n.js` | ok |

Not checked on a device: playback at home over Wi-Fi (`lan` is off until the owner turns it on).

## Phase 3 (lot 2) — 2026-11-26

Apps follow the source policy when signed in; TMDB notice in the apps; server circuit breaker.

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 135 tests, **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |
| App (PC, shared with TV) | `gradlew :app:test` | 672 tests, 0 failures (+4 `SourceAccessTest`) |
| TV | `gradlew :tv:compileReleaseKotlin` | compiles |

Not checked on a device: an app signed in to a member account (no member yet).

## Onboarding and key loans — 2026-11-26

Change `openspec/changes/onboarding-and-key-loans`.

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 132 tests (+5 `KeyLoansTest`), **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |
| Web | Chrome, 127.0.0.1:25570, owner account | Getting started, Account › Key loans (switch off, no loans), TMDB page lending hint with no other account |

Not checked on screen: a real loan between two accounts (no member exists yet; covered by `KeyLoansTest`), 390 px.

## Phase 3 (lot 1) — 2026-11-26

Change `openspec/changes/provider-policy` (A4, attribution).

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 127 tests (+5 `ProviderPolicyTest`), **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |
| Web | Chrome, 127.0.0.1:25570 | Sources › Web sources lists 6 sites at "Moi seulement"; Credits page shows the TMDB notice |

## Phase 2 — manage-members — 2026-11-26

Working tree on top of the Phase 1 changes. Production data and the running server were left in place.

| Check | Result |
| --- | --- |
| `gradlew :server:installDist :server:compileTestKotlin --console=plain` | Passed. The application and the new migration, Access JWT, permission, cascade, password and relay tests compile. |
| `openspec validate manage-members --strict` | Passed. |
| Web JavaScript syntax and CRLF-aware diff check | Passed. |
| Chrome against the newly built Ktor server with independent, temporary data | Owner setup, local join, pending list and cancellation, receipt removal, member deletion, incorrect and correct current password, other-device sign-out, and cross-account session isolation passed. |
| Chrome at 1280 px desktop and 390 px mobile viewport | Owner in French and member in English checked on screen. Captures and an invitation cancellation GIF in `renders/phase-2-manage-members/`. |
| Chrome on the running local instance at `127.0.0.1:25570` and the remote domain | Local sign-in page reached; remote redirect reached Cloudflare Access. Signed-in remote join and the Phase 1 remote-video banner remain untested. |
| Independent JUDGE review | Corrections accepted after re-review. |
| Phase acceptance | Owner-run `:server:test` remains pending. `:core:test` and `:app:test` were not run in this pass. Targeted SSRF coverage remains in the Phase 1 `HardeningTest` suite, pending the same owner run. |

The existing `CatalogTest:86` failure was recorded by Phase 1. This pass did not re-run that test or change the catalogue behaviour.

## Phase 2 — 2026-11-26

Change `openspec/changes/manage-members` (S5). Reviewed by a second session (JUDGE role): invite e-mail
taken only from the verified Access JWT, joins outside the PC need the matching e-mail, member removal cascades and
stops the member's streams, passphrase change re-checks the current one and revokes the other sessions.

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 122 tests, **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |

Known limit: with `lan=true`, a join from another device at home is refused (only the PC itself skips the e-mail
check); invite from the PC or through Access.

## Phase 1 — 2026-11-26

Change `openspec/changes/harden-private-server` (S1, S2, S3, S10).

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 116 tests (+8 `HardeningTest`), **1 failure = the Phase 0 baseline** (`CatalogTest:86`) |

No new failure. The whole-repo suites were not re-run (no change outside `server/`, `web/`, `tools/`, `docs/`).

## Phase 0 baseline — 2026-11-26

Commit `3f414ec` plus uncommitted web/server work (sign-in flow, PC key import).

| Suite | Command | Result |
| --- | --- | --- |
| Server | `gradlew :server:test` | 108 tests, **1 failure (baseline)** |
| Whole repo | reported by `docs/audit-2026-11-25.md` | 631 tests, 0 failures (2026-11-25, not re-run) |

Baseline failure: `CatalogTest` › "home uses the native shelf order and a shelf fetches only its own list"
(`server/src/test/kotlin/com/sokoul/server/CatalogTest.kt:86`): planning the home now makes an upstream call, so
`seen.isEmpty()` fails. Unrelated to this session's changes (they do not touch the catalogue); to be fixed or the
test updated in Phase 5 (resilience of the home rows).

Data backed up before any change: `%LOCALAPPDATA%\SokoulServer\backups\sokoul-server-20261126-160050.db`.
