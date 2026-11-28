# Tasks

The method for every rewrite task is design D0: scenarios and fixtures first, then the implementation, then the old
file and its `docs/third-party` line are deleted in the same commit.

## 1. Lot 0 · Sokoul-only naming (done 2026-11-25)

- [x] 1.1 Removed every upstream name from the code, docs, openspec and tools. The licence notice is kept only in
  `docs/third-party/README.md`, which lists the derived files.
  - Check: `git grep -i movix -- . ':!docs/third-party'` returns nothing.
  - Extraction tests 54/54, Mainapi 1014/1014, proxiesembed 7/7, API/tests 2/2.

## 2. Lot 1 · Rewrite the derived Kotlin (apps only, no server needed)

Written 2026-11-25 from the behaviour the callers need, with new tests.
- Verified 2026-11-25: `:core:test` 109/109, `:app:test` 637 (3 skipped, 0 failures), `:tv:testReleaseUnitTest` 6/6,
  and the TV APK builds.
- Still to check on devices: the review page render, disguised HLS playback on PC and TV, and a PC ↔ TV party.
- Test isolation fixed on the way:
  - `app` tests now use their own data folder (`sokoul.data`); playback tests had written fake starts into the user's
    real `start-log.txt`, which made `SettingsTest` hang;
  - `SettingsTest` opens an empty start log;
  - the catalogues lost 43 texts the app no longer shows.

- [x] 2.1 `Taste` (recommendations): own model.
  - Engagement per viewing has diminishing returns and rewards finishing.
  - Feature shares are normalised per family; a candidate is scored only on the signals it carries.
  - The ranking spreads genres.
  - Check: `DiscoveryTest`, new `TasteTest`.
- [x] 2.2 `YearReview`: own viewing styles (8, with their rules written in the code) and "chapters" (following months
  led by one genre) instead of the former personas and eras. The review page has new FR/EN texts and 7 translations,
  and its style card is monochrome (DESIGN.md).
  - Check: `YearReviewTest`, plus `:app:renderScreens` on the review page.
- [x] 2.3 `SegmentedSeasons`: own model (segment / whole episode), a registry of segmented shows with their code fixes,
  and an uncoded long entry split into parts.
  - Check: `SegmentedSeasonsTest` (6 former scenarios + 2 new).
- [x] 2.4 `DisguisedTs` (core) + `DisguisedTsDataSource` (TV) replace the PNG-only envelope parser. They find the TS
  payload by sync alignment behind a PNG, JPEG or GIF.
  - Check: `DisguisedTsTest`, `DisguisedTsReaderTest`, plus playback of a disguised HLS source on PC (relay) and TV.
- [x] 2.5 `PartySyncEngine`: own clock (median of the shortest round trips, server hold time excluded), timeline and
  steering (dead band 0.1 s, ±5 % speed, jump from 1 s, cooldowns).
  - Check: `PartySyncEngineTest` (9 scenarios), plus a party between PC and TV.

## 3. Lot 2 · Shared `sources` module

- [x] 3.1 (2026-11-25, `fbc20a1`) Create `sources/` (JVM, no Compose). Move the web sources, `NativeEmbedResolver` and their tests out of `app/`.
  Check: `:sources:test`, `:app:test`, TV APK builds.
- [x] 3.2 (2026-11-25, `360e39e`, wired in the apps first with the JS runtime as fallback) Own Kotlin extractors for the eleven hosts (Vidmoly, Voe, Uqload, Doodstream, Sibnet, Fsvid, Vidzy…), from
  recorded fixtures. QuickJS only where a player must execute. Check: fixture tests per host, plus a live check with
  `sourceAudit`.
- [~] 3.3 (2026-11-25: the 7 server-only sites are dead or blocked, see sources/SITES.md; kept aside at the owner's request) Own implementations of every web source the apps read through the old server today (`WebSources.kt:240-263`):
  PurStream, FStream, Cpasmal, Wiflix, Coflix, Omega, J1F, SwiftFlow, KissKH, VoirDrama, plus Darkiworld and Anime-Sama
  on the server side. Some already exist in the app (`CoflixDirect`, `FStreamDirect`, `PurStreamDirect`,
  `VoirDramaDirect`, `AnimeSamaDirect`) and move to `sources/`.
  - Check: a source table in this file, with fixture tests and a live result per source.
  - Rule: no source is lost. The old server stays until every row shows the new one finding at least what the old one
    found on the same titles (`sourceAudit`).
- [ ] 3.4 Delete `extraction/` and the derived parts of `extractor/`. Check: no `Derived third-party code` header left in
  these folders.

## 4. Lot 3 · Server skeleton and private access

- [x] 4.1 (2026-11-25) `server/` module: Ktor 3.0.3 (Netty), config file, SQLite + migrations, structured logs
  without secrets, health route. Check: `:server:test` 30/30 (`ServerConfigTest` 7, `DatabaseTest` 5, `ServerTest` 7,
  `AccessGateTest` 11).
- [x] 4.2 (2026-11-25) Bind localhost; Cloudflare Access JWT verification (RS256, JDK only); LAN switch. Check:
  `AccessGateTest` and `ServerTest` cover a valid assertion, missing, forged, tampered, wrong audience, wrong issuer,
  expired and `alg: none` assertions, plus loopback-only, LAN and Cloudflare-without-Access refusals.
- [x] 4.3 (2026-11-25) `tools/server.ps1` / `server.sh`: run, install as a service, back up, and set up the tunnel
  (documented step by step in `docs/server.md`). Check: dry runs of `tunnel`, `install-service` and `backup`. The
  tunnel and Access application themselves are still to be created by the owner.

## 5. Lot 4 · Accounts, devices, sessions

- [x] 5.1 (2026-11-25, server side) Owner account (passphrase, then passkey); invitations only by the owner.
  - `POST /api/setup` (loopback only, once), PBKDF2-HMAC-SHA256 310 000 rounds, login limited to 5 failures per
    15 min per address and per account, single-use 24 h invitations (`/api/invites`, `/api/auth/join`).
  - Still to do: passkeys (WebAuthn).
  - Check: `AccountsTest` 10/10.
- [x] 5.2 (2026-11-25) Sessions: hashed tokens, sliding expiry, a device list, revocation.
  - 32-byte tokens stored as SHA-256, 30-day sliding expiry recorded at most hourly, `GET/DELETE /api/sessions`,
    `/api/auth/logout`; `SessionStore` replaces the stub authenticator.
  - Check: `SessionsTest` 7/7, including a scan proving the database never holds a clear token.
- [x] 5.3 (2026-11-25, server side) Device link by code and QR (TV shows a code, a signed-in phone or computer confirms). Check: tests plus a real
  TV → phone link.
  - `/api/link/start|confirm|poll` and the temporary `/link` page (FR/EN, no external assets, strict CSP).
  - Check: `DeviceLinksTest` 6/6. The real TV → phone link waits for the app side (5.4).
  - `:server:test` 54/54 (AccessGate 12, Accounts 10, Database 5, DeviceLinks 6, ServerConfig 7, Server 7, Sessions 7).
- [x] 5.4 (2026-11-25, Settings side) App side: "Compte Sokoul" in Settings and in onboarding (code/QR, never a keyboard on the TV).
  - `com.sokoul.pc.account`: `SokoulAccount` (setup, login, link start/poll, me, sessions, revoke, logout; poll respects
    `interval`, `428` waits, `429 slow_down` adds 5 s, `410` ends; error codes in plain FR/EN words), the session token
    stored like the service keys (`api_key_sokoul_session`) and the address as `sokoul_server_url` (default port 25570),
    `SokoulAccount.session()` for Lot 6. Settings › Content sources › "Sokoul account" opens `AccountScreen`: code
    (112 sp) + QR of `<server>/link?code=…`, countdown, new code on expiry, "Connected as …"; sign-in by name on PC and
    tablet, owner creation on the server's PC; devices with a second-press sign-out. Render mode `account-panel`.
  - Still to do: the onboarding step, and a real TV → phone link on the Google TV.
  - Check: `AccountTest` 18/18 (MockWebServer: link, expiry restart, slow_down back-off, error words, no token in text, panel states); `SettingsTest` 14/14, `SourcesPageTest` 6/6.

## 6. Lot 5 · Credentials vault and the "API et sources" page

- [x] 6.1 (2026-11-25, `Vault`, migration 4) Vault: AES-256-GCM, wrapped key, masked hints, verdicts. Check: tests that no route returns a clear secret. Per-value nonce, AAD `user_id|service`, data key wrapped by the owner-only `vault.key` (config `vault.keyFile`); `GET/PUT/DELETE /api/credentials`; `VaultTest` scans the database file for the clear values. The apps save accepted keys to the account and show its masks ("In your account").
- [x] 6.2 (2026-11-25, `ServiceCheck` in :core) Validation for every service through `CredentialValidator`. One implementation shared by the apps (`CredentialValidator`, `ProviderProbe` delegate to it) and the server: the ten keyed services, Real-Debrid, Xtream and M3U.
- [x] 6.3 (2026-11-25, `b19901a`, `ServiceGuides`) Tutorials per service (FR/EN): what it adds, how to get it, cost, privacy. One source for the app and the web.
- [ ] 6.3b Found while writing the guides: OpenSubtitles without a user sign-in allows only 5 downloads per 24 h per IP address (add the user's OpenSubtitles login); fanart.tv: checked 2026-11-25 with the owner's key, sent as `api_key` it returns the same 132 images for Inception as `client_key`, so nothing to change.
- [ ] 6.4 Settings page "API et sources" (with `settings-redesign` 5.x). It uses the onboarding cards and opens a
  tutorial sheet per service. Check: renders against the Figma boards, plus a tablet capture.

## 7. Lot 6 · Profiles and sync

- [x] 7.1 (2026-11-25) Profiles, resume points, history, My List, alerts; changes merged by timestamp per item.
  Server migration 3 (`sync_cursor`, `sync_profiles`, `sync_resume`, `sync_my_list`, `sync_title_alerts`), `GET/POST
  /api/sync` with a per-account sequence cursor, last writer wins (tie: server), tombstones, bounded requests.
  History is the resume table, so it travels with it. Profile codes travel as the app's digest (with its salt id) only.
  Check: `SyncTest` 9/9 (LWW and ties, tombstones, cursor pages across types, `cursor_ahead`, two accounts apart,
  limits, clock skew, kids flag and digest), server suite 63/63.
- [x] 7.2 (2026-11-25) First sign-in uploads the device's local `sokoul.db` data (`SyncEngine`, empty shadow → every
  - Real data, 2026-11-25: a copy of the owner's sokoul.db (1 profile, 53 resume points, empty My List, no alerts) went up to a throwaway server and came back identical on an empty device (`:app:syncRoundTrip`, SAME).
  profile and item is sent). Check: `SyncEngineTest` (first upload of three profiles with resume, list and alerts; the
  account's first profile keeps its name). Not done: the run on a copy of a real database, left to the owner, as
  tests here never open `%APPDATA%\SokoulPC`.
- [x] 7.3 (2026-11-25) Apps sync in the background and work offline: `sync_shadow` dirty rows are the queue; a cycle at
  start, every 5 min in front, on return to the front, when the account panel opens and 5 s after saved progress;
  "Last synced at …" or the reason in the account panel. Check: `SyncEngineTest` 9/9 (both ways, newer local wins,
  tombstones, offline then flush across a restart, two profiles apart, a profile removed elsewhere, signed out does
  nothing, panel line); `ProfilesTest` 7/7, `AccountTest` 20/20, `TitleAlertsTest` 3/3.

## 8. Lot 7 · Streams on the server

- [x] 8.1 (2026-11-25, web side) Source resolution endpoint, using `sources/`. `GET /api/play/versions`, `POST /api/play/start`
  (`Playback`): PurStream, Coflix, FStream, VoirDrama and Anime-Sama (anime only) with the caller's own TMDB key, host
  extraction through `Hosts`, ranked French audio then quality. Real-Debrid not yet (its search is in the PC app only).
  Check: `PlaybackTest` (fake site and host).
- [~] 8.2 (2026-11-25, server side) Signed relay, plus the HLS remux for Safari (ffmpeg). Check: an MKV with AC3 plays in Safari on the iPhone.
  `StreamRelay`: opaque 256-bit ids bound to the session, 6 h, HMAC-signed child addresses, playlists rewritten,
  disguised segments unwrapped, ranges, no private addresses; `Remuxer`: ffprobe decision, fMP4 HLS (video copy, AAC
  when needed), stopped after 30 min idle. Check: `PlaybackTest` 13/13 including a real ffmpeg remux of an MKV with
  AC3. Still to do: the iPhone check, and AC3 inside HLS sources (relayed as is).
- [ ] 8.3 IPTV lease (D6). Check: two devices, the second one is told and can take over.
- [x] 8.4 Watch party over WebSocket.
  2026-11-28: `WatchParties` on the native server (`/api/party/create|join` with a session, then
  `/api/party/<id>/socket` with the room token), same events as the Socket.IO server. The apps use the account's
  server; the "server address" field and socket.io-client are gone. Checks: `WatchPartyTest` (server, 3) and
  `WatchPartyServerTest` (two app clients against the server started in the test: create, join by code, chat,
  play/pause, next episode, leave).
  The account cloud has the same rooms and events (`cloud/src/party.ts`, a Durable Object), since the devices are
  linked to the cloud; `cloud/test/party.test.ts`. Live once the owner deploys the Worker.

## 9. Lot 8 · Switch-over and removal

- [x] 9.1 Apps point to the new server; the old routes are no longer called (`git grep "/api/"` in the apps).
  2026-11-28: the PC app no longer asks the legacy backend. The web sites (`WebSources`) and Anime-Sama
  (`AnimeSamaSource`) are read by the app itself; the host-link tool unlocks with the user's own Real-Debrid key;
  the Streamed sport (closed upstream) was removed from the app, the server and the web client; the "Sokoul server"
  source card, its onboarding sheet, guide and `mainapi_url`/`mainapi` keys are gone; the watch party runs on the
  native server (8.4).
- [x] 9.2 Delete `API/`, `docs/third-party/MOVIX-LICENSE` and the upstream row and derived-code section of
  `docs/third-party/README.md`.
  2026-11-28: `API/` is removed from the repository; its Node extraction adapter moved to `extraction/node` (the
  extraction tests run it, 54/54). `MOVIX-LICENSE` and the attribution stay: the extraction runtime and the extractor
  bridge are still derived code (only the Server row left the list). The Docker containers still run from their
  built images for devices on 1.1.7; stopping them and deleting the `mysql-data` volume wait for the owner.
- [x] 9.3 Update README, `docs/architecture.md`, `docs/building.md` and `docs/configuration.md`.
  2026-11-28: also `docs/data.md`, `docs/testing.md`, `docs/contributing.md`, `PRODUCT.md`, the threat model and the
  provider inventories.

## 10. Next change (not in this one)

- Web client (PWA) for iPhone and iMac, behind the same private access.
