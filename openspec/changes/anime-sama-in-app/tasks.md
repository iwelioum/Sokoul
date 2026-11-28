## 1. Direct client

- [x] 1.1 `AnimeSamaSite` parsing (search results, season cards, declared languages, episode players and references, reference parsing) ported from `animeSamaCatalog.js` and the route, with the server's fixtures as tests.
- [x] 1.2 Secure DNS for `anime-sama.*` (D3) with private answers refused.
- [x] 1.3 `AnimeSamaDirect` client: search, catalogue, episode counts, episode players, reference resolution (D4, D5), same JSON shape as the server (D1).

## 2. Wiring

- [x] 2.1 `AnimeSamaSource` falls back to the direct client when the server lookup is unavailable (D2); timings name the path.
- [x] 2.2 `AppSetup` wiring; TV build.

## 3. Verification

- [x] 3.1 Unit tests (parsing, references, expired token, fallback only when the server is down).
- [x] 3.2 Live, installed PC build with Docker stopped: Frieren episode with Anime-Sama VF listed and playing; with Docker running: server path unchanged.
- [x] 3.3 TV build and check.

## 4. Results (2026-11-18)

- Unit: AnimeSamaDirectTest 8/8 (server fixtures: cards, languages, references, legacy players, rejected references, DoH answers, server off → site read, server on → site untouched); AnimeSamaSourceTest 9/9.
- Live, installed PC build, Docker stopped: Frieren S1E10, "anime-sama server unavailable, reading the site", 3 VF and 3 VOSTFR in 2.5 s; VF ansembed played through the local extractor (1920×1080, time advancing).
- TV (Formuler), Docker stopped: same 6 links; the server attempt bounded to 8 s for the search (it took 22 s before), VF listed at about 12 s from the start of the search.
- Anime-Sama no longer waits for the web sources' server setting (`RealSources`: skipped only by a search ahead).

## 5. Web sources in the app (user decision: no Docker)

- [x] 5.1 `WebSources(direct = …)`: a ported source is read by the app in the server's answer shape; others still ask the server (3 s connect timeout).
- [x] 5.2 PurStream (`PurStreamDirect`): status page → API host, search by French and original title, work recognised by a TMDB image (`TmdbClient.namesAndImages`), film and episode streams. Fixes found live: the CDN refuses OkHttp's User-Agent (403; web streams now send a browser's), and the film probe took an HLS playlist's size for a fake file (`StreamProbe` ignores playlist sizes). Live: Inception and The Handmaid's Tale S04E06 play with the French track. PurStreamDirectTest 3/3.
- [x] 5.3 Coflix (`CoflixDirect`): search grid, film or `/episode/<slug>-<S>x<E>/` page, `cfServers` + `cfPlayerToken`, lecteurvideo hosts (base64), server title similarity ported rule for rule, TMDB poster preferred; secure DNS extended to coflix/french-stream (server's list). Live: Inception and Breaking Bad S01E01 play in VF (uqload).
- [x] 5.4 FStream (`FStreamDirect`): search rows carry TMDB posters (identity), `film_api.php` / `episodes_p.php`; a series is found first by its TMDB id (`get_seasons.php?serie_tag=s-<id>`), then by search. No account needed. Live: Inception (Uqload) and Breaking Bad S01E02 play in VF; its "Premium" (fsvid) player opened without frames (TimedOut), left for the extractor.
- [x] 5.10 VoirDrama (`VoirDramaDirect`, series, VOSTFR): search, season page matched by its air date (`TmdbClient.namesAndImages` now gives season dates), `thisChapterSources`. Live: Squid Game S01E01 plays (Voe).
- [x] 2026-11-28 live check of the home pages from the PC: Cpasmal (www.cpasmal.rip), J1F (1jour1film1126b.shop) and
      Wiflix (flemmix.co) answer 200 with their real page and no "Just a moment" wall; the Kotlin sources use these
      addresses. flemmix.rip still leads to the neufneuf.space gate (5.6 note). Search and playback: run :app:sitesAudit.
- [ ] 5.5 Cpasmal and 5.7 J1F: Cloudflare "Just a moment" for any non-browser TLS client (the server used CycleTLS with Chrome's JA3 and proxies; J1F's domain also moved to 1jour1film1126.shop). Not portable to OkHttp; needs a browser engine or a server/worker that passes the challenge.
- [ ] 5.6 Wiflix: flemmix.rip now redirects to an "Accès sécurisé" gate (neufneuf.space).
  - 2026-11-28 live, search and playback (`:app:sitesAudit`, 8 titles): Cpasmal and Wiflix `UNAVAILABLE blocked` on
    all 8, J1F `NOT_FOUND` on all 8. Cpasmal's search answers `403 cf-mitigated: challenge`, flemmix.co's search
    `Bot shield active.`: the home pages answer, the searches do not (the earlier home-page check alone said too
    little). The legacy backend fails too today: Cpasmal 503, Wiflix "aucun proxy disponible", J1F finds the film
    page but no `J1F_SRV`.
- [ ] 5.8 SwiftFlow and 5.11 KissKH: no base URL (nor SwiftFlow key) in the user's server settings — they never answered there either.
  - 2026-11-28: KissKH no longer needs a setting: the apps reach it through the catalogue DNS (6/8 audit titles).
    SwiftFlow still has no base URL or key in the settings (`NOT_FOUND` at once, no request).
- [x] 5.9 Omega: French-Stream's IMDb catalogue, same site as FStream (ported); not duplicated.
- [x] 5.12 Checks: WebSitesParseTest 4/4, PurStreamDirectTest 3/3, AnimeSamaDirectTest 8/8, AnimeSamaSourceTest 9/9, MultiSourceSearchTest 6/6, PlaybackTest 93/93. TV (Formuler), no Docker: Inception lists FStream, Coflix and PurStream read by the app; FStream · Uqload plays.
