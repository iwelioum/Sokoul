## Native KissKH source

- [x] Add a bounded direct HTTPS KissKH client and a pinned bundle hash/algorithm verifier. Code check 2026-11-28:
      `sources/.../kisskh/KissKH.kt` (bounded body, SHA-256 of the bundle and module checked every 15 min).
- [x] Add `KissKH : WebSource` for TMDB title matching, movie lookup, and exact series episode lookup. 2026-11-28 live
      (`:app:sitesAudit`): a near name with another number was taken ("Vice-versa 2" -> the Thai "Vice Versa");
      fixed, numbers must now agree (`anotherNumberIsAnotherWork`).
- [x] Register KissKH in `DefaultSources` and the owner-only provider registry (`server/.../Playback.kt`,
      `Providers.kt` `Rights.UNVERIFIED_SITE`).
- [x] Add MockWebServer tests for direct requests, matching, signed episode request construction, returned media URL validation, and refusals (`KissKHTest` 10/10).
- [ ] Update provider inventory, compliance table, server configuration guide, and threat model. Inventory, compliance
      and threat model name KissKH (2026-11-28); `docs/server.md` does not yet.
- [x] Run `.\gradlew.bat :sources:test :server:test :server:installDist --console=plain` and record test counts.
      2026-11-28: sources 161, server 166, all pass (full JVM suite 1240, 5 skipped).
- [ ] Install the distribution with the Windows service helper and verify `/health` and a live KissKH playback.
      2026-11-28: the installed server answers `/health` (0.1.0); live through the source itself, 6 of 8 audit titles
      found (Arcane gives a direct HLS link and the framed player, the others only the framed player, which only the
      web client shows). A playback through the installed server, signed in, is still to do.

## Streamed status

- [x] Verify the official site state: it announces closure and redirects the former stream documentation to the closure page.
- [ ] Keep the legacy sports dependency out of the native server configuration after confirming an active authorized replacement with the owner.
