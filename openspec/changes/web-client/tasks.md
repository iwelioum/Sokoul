# Tasks

## 1. Server side
- [x] 1.1 (2026-11-25) Serve `web/` at `/` (cache headers, CSP, no third-party assets). Check: server test (`WebFilesTest` 6/6: CSP, cache, client routes, traversal).
- [x] 1.2 (2026-11-25) Catalogue endpoints using the caller's own TMDB key from the vault (home rows, title, search). Check: tests (`CatalogTest` 7/7: needs_key, FR/EN, cache, continue watching, per-user keys).
- [~] 1.3 (2026-11-25, server side done, docs/server.md "Web client API") Sources + relay + HLS remux (sokoul-server 8.1–8.3). Check: an MKV with AC3 plays in Safari on the iPhone.

## 2. Web client
- [ ] 2.1 Shell: manifest, icons, safe areas, sign-in, profile choice. Check: installs on the iPhone home screen.
- [ ] 2.2 Home, title, search with the monochrome design. Check: screenshots iPhone 16 Pro Max and iMac widths.
- [ ] 2.3 Player (HLS.js where needed, native HLS on Safari), resume points through sync. Check: resume on TV after web.
- [x] 2.4 Sources et clés and account pages from the same data as the apps. Shared service guides, verified credential
  forms and masked statuses on the web. The PC app can import local credentials into the signed-in account.

## 3. Distribution
- [ ] 3.1 docs: open the private address on the iPhone, "Add to Home Screen"; on the iMacs, Safari or the PC app for macOS.

## 4. PC feature parity

Use the running PC app and its Kotlin implementation as the reference for the content, actions and navigation of each screen.

| Area | Web coverage | Open work |
| --- | --- | --- |
| Catalogue | Shared PC page plans, editable shelf order and visibility, featured carousel, Top 10, studios, genres, moods, platforms and collections | Release reminders, personalised year review, exact studio shelves and trailer autoplay |
| Title and search | Info panel, trailers, cast and crew filmographies, similar titles, providers, collections, category filters and IPTV channel search | Person and title enrichment from the optional providers, search suggestions and the complete native anime match rules |
| Account and library | Profile creation and editing with PIN, invitations, device sessions, synced list, followed titles and viewing history | Native-only profile tools and passkeys |
| Anime and manga | Shared AniList rows, calendar and work relations, MangaDex chapters and reader, browser bookmarks | Local CBZ/ZIP import, cross-device reading progress, adaptation notes, openings and filler badges |
| Playback | Progress, source fallback, next episode, available audio tracks and online subtitles with delay control | Full Real-Debrid discovery and transfers, subtitle translation, watch parties, Safari verification |
| IPTV | Xtream and M3U direct channels, favourites, personal channel collections, recently watched channels, Xtream guide, replay and subscription VOD | M3U replay and VOD, group ordering, timeshift controls, reminders and recordings |
| Sport | Calendar, scores, IPTV sports channels and the legacy event relay | Match-to-guide linking and verification of playable events on a reachable provider |
| Settings | Sources and keys with shared guides, menu and shelf arrangement, playback preferences and web interface language | Native device controls and remaining display, audio and language options |

## State check 2026-11-28

- Code: `web/manifest.webmanifest`, safe-area insets and `dvh` in `app.css`, sign-in and profile choice (2.1); Home,
  Title and Search screens (2.2); `screens/player.js` with HLS.js (`vendor/hls.min.js`) and resume points through
  sync (2.3).
- Headless Chrome on `MOCK_CLOUD=1 node web/dev/mock-server.mjs`, 430x932 and 2560x1440: Home, Search and Title
  render without a console error. Found: with no genre links, Search showed a lone "Explorer" heading; now nothing.
- Still to do on the owner's devices: "Add to Home Screen" on the iPhone, playback and resume on the TV after web.
