## Why

Anime-Sama, the main source of French dubs (VF) for anime, is only reached through the Sokoul server (Mainapi in Docker). When Docker is not running, anime VF and the web hosters vanish without a word, and the TV depends on the PC being on. The app can do the same work itself: the site answers through a secure DNS lookup, and the app's local extractor already opens the site's players.

## What Changes

- A direct Anime-Sama client in the app: catalogue search, the work's season cards, season pages per declared language, episode players, and the site's tokenised player references resolved on demand.
- Anime-Sama hosts resolved through DNS over HTTPS (public resolvers addressed by IP), refusing private or loopback answers; every other host keeps the system DNS.
- `AnimeSamaSource` uses the direct client when the Sokoul server is unreachable; with the server up, the current behaviour is unchanged.
- Direct links are opened by the existing local extractor (`NativeEmbedResolver`), on the PC and the TV.
- Anime-Sama steps in the source timings say which path answered (server or direct).

## Capabilities

### New Capabilities
- `anime-sama-direct`: reading Anime-Sama from the app without the Sokoul server.

### Modified Capabilities
None.

## Impact

- New `app/src/main/kotlin/com/sokoul/pc/playback/sources/AnimeSamaDirect.kt` (parsing and client) and its test with the server's fixtures copied to `app/src/test/resources/animesama/`.
- `AnimeSamaSource` (fallback), `AppSetup` (wiring). Shared with the TV (no `syncShared` exclusion needed: OkHttp only).
- No new dependency. The server code (`API/Mainapi`) is unchanged and stays the preferred path when it runs.
