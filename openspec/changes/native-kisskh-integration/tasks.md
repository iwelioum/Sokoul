## Native KissKH source

- [ ] Add a bounded direct HTTPS KissKH client and a pinned bundle hash/algorithm verifier.
- [ ] Add `KissKH : WebSource` for TMDB title matching, movie lookup, and exact series episode lookup.
- [ ] Register KissKH in `DefaultSources` and the owner-only provider registry.
- [ ] Add MockWebServer tests for direct requests, matching, signed episode request construction, returned media URL validation, and refusals.
- [ ] Update provider inventory, compliance table, server configuration guide, and threat model.
- [ ] Run `.\gradlew.bat :sources:test :server:test :server:installDist --console=plain` and record test counts.
- [ ] Install the distribution with the Windows service helper and verify `/health` and a live KissKH playback.

## Streamed status

- [x] Verify the official site state: it announces closure and redirects the former stream documentation to the closure page.
- [ ] Keep the legacy sports dependency out of the native server configuration after confirming an active authorized replacement with the owner.
