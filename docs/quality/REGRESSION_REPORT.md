# Regression report

One section per phase of the private-infrastructure plan, newest first. Each records what was run, on which commit,
and the result. A failure that existed before a change is listed as "baseline", never hidden.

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
