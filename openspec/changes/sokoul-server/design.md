# Design

## D0. Rewrite method

The derived files are replaced from requirements, not translated:
1. Write down what the old code must do as scenarios (specs in this change) and recorded fixtures (real responses
   saved as test data).
2. Write the tests from those scenarios.
3. Implement in Sokoul's own structure (types, modules, error model), without keeping the old file layout, names or
   control flow.
4. Delete the old file and its line in `docs/third-party/README.md` in the same commit.

**Why:** what the licence protects is the written code, not the features. A new implementation written against tests
is Sokoul's own and is also where robustness comes from (typed results, bounded retries, timeouts, tests).

## D1. Kotlin and Ktor, sharing the apps' code

`server/` is a Kotlin JVM module using Ktor (Netty), kotlinx.serialization and coroutines, like the apps.

**Why:**
- the scrapers, extractors, TMDB client, IPTV parser and credential checks already exist in Kotlin in the apps; the
  server reuses them instead of keeping a second implementation in JavaScript and Python;
- one language, one build and one test runner for the whole project;
- the JVM runs on the owner's Windows PC, on macOS and on an ARM Linux VM.

**Rejected:**
- keeping Node: it is a second copy of every source, and the derived code would still need rewriting;
- Cloudflare Workers: no long-running extraction, no ffmpeg, 10 ms CPU on the free plan.

## D2. A shared `sources` module

The web sources (`playback/sources/*Direct.kt`), the embed resolver and the extractors move from `app/` into
`sources/`, a JVM module with no Compose dependency. `app/`, `tv/` (through `app`) and `server/` depend on it.

**Why:** the server and the apps must resolve a title the same way. This is also the first step towards a Kotlin
Multiplatform layout (audit §3, step 10).

## D3. SQLite, one file

There is one database, `sokoul-server.db`, with WAL mode and versioned migrations at start-up. It has no Redis: rate
limits, leases and short-lived codes are held in memory with expiry, and the few that must survive a restart are stored
in SQLite.

**Why:** a private instance has one to a few users. MySQL + Redis means two services to run, update and back up for no
gain.

## D4. Private access, two locks

1. **Network:** the server binds `127.0.0.1` (and the LAN only when the owner turns it on). From outside, it is reached
   only through Cloudflare Tunnel + Cloudflare Access (free plan: an e-mail allowlist with one-time codes). When the
   `Cf-Access-Jwt-Assertion` header is present, the server checks it against the team's public keys.
2. **Application:** every route except health and the device-link page needs a Sokoul session.
   - Sessions are opaque random tokens, stored hashed, with a 30-day sliding expiry and per-device revocation.
   - The owner signs in with a passphrase or a passkey (WebAuthn).
   - Google and Discord sign-in are dropped.

**Why:** either lock alone is one mistake away from exposing the IPTV account and the keys. Tailscale stays a
documented alternative for devices that cannot use Access.

## D5. Credentials vault

- Each credential is a row (user, service, encrypted blob, masked hint, last-check time, verdict).
- Encryption is AES-256-GCM. The data key is wrapped by a master key from the OS keystore or a file outside the
  data folder.
- The API returns only the hint (`•••• 1234`) and the verdict.
- Validation reuses the apps' `CredentialValidator`.
- Each service has a tutorial: what it adds, how to get the key (numbered steps, links, screenshots), what it costs, and
  what Sokoul does with it. The same text is used in the app and on the web.

## D6. IPTV lease

Before a live or VOD stream on an Xtream/M3U account starts, the server takes a lease for that account (one holder, a
heartbeat every 20 s, expiry after 45 s). A second device gets a plain answer: "Already playing on Salon TV". It is
offered "Watch here instead", which ends the other stream.

## D7. Media relay and Safari

- Relay URLs are signed with HMAC, bound to a session, and expire after 6 hours.
- MKV, or audio that Safari cannot play (AC3/E-AC3/DTS), is remuxed on the fly to fMP4 HLS by ffmpeg. The video is
  copied, and the audio is transcoded to AAC only when needed.
- No open proxy: the server only relays URLs it resolved itself.

## D8. Order

Lots are ordered so that every lot ships something usable and the old `API/` keeps working until lot 9 removes it.
