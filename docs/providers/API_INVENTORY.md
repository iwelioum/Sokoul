# API inventory

Every outside service the code calls, as found in the code on 2026-11-26. "Apps" = PC (`app/`) and Android (`tv/`,
which compiles the app sources). "Server" = Ktor server (`server/`). "Legacy" = old Node/Python backend (`API/`).
Per-user = each account brings its own key (server vault or app settings). Terms, quotas and licences per service
belong in `PROVIDER_COMPLIANCE.md` (Phase 3); this file is the factual map.

Not found in the code: Trakt, Prowlarr, Torznab, Jackett, Wastream, Qloo. Tailscale appears in docs only.

## Shared building blocks

| Piece | File | What it gives |
| --- | --- | --- |
| `ServiceCheck` | `core/src/main/kotlin/com/sokoul/credentials/ServiceCheck.kt` | Service list (`SERVICES`), hosts, one real check call per key, Accepted / Refused / Unreachable |
| `ServiceGuides` | `core/src/main/kotlin/com/sokoul/credentials/ServiceGuides.kt` | User-facing guides; served at `GET /api/service-guides` |
| `ProviderHttp` | `core/src/main/kotlin/com/sokoul/pc/data/providers/Providers.kt` | SQLite cache with TTL and stale fallback, `SingleFlight`, 2 calls per service, pause after 401/403 (10 min doubling to 24 h) and 429 (`Retry-After`) |
| `TmdbClient` | `core/.../iptv/data/net/TmdbClient.kt` | TMDB cache with per-call TTL, stale fallback |
| `RealDebridApi` | `core/.../debrid/RealDebridApi.kt` | 260 ms pacing, 429 retry |
| `onlyPublicInternet()` | `server/.../LiveTv.kt:259` | DNS filter refusing private answers |
| `StreamRelay` | `server/.../StreamRelay.kt` | Socket-level private-address refusal, signed capabilities |
| `FailureLimiter`, `RateLimiter`, `ConcurrencyLimiter` | `server/.../Limits.kt` | Server rate limits |

The server pauses a failing site (`CircuitBreaker`, Phase 3) and the owner can cut any provider from the control centre for every call the server makes (`ProviderGate`, Phase 6). The PC and TV apps call TMDB, Real-Debrid and the subtitle services themselves, so a cut does not reach them yet (docs/quality/KNOWN_LIMITATIONS.md); calls and failures over 24 h are counted for the licensed services and the sites.

## Keys, accounts and enrichment

| Service | Host | Purpose | Auth | Called by |
| --- | --- | --- | --- | --- |
| TMDB API | api.themoviedb.org | Catalogue, details, search, trailer metadata, providers | Per-user key; account Worker uses a shared API Read Access Token in Authorization | Apps, Server, Legacy, account Worker |
| TMDB images | image.tmdb.org | Posters, backdrops, logos | None | Apps, Web (direct) |
| Real-Debrid REST | api.real-debrid.com/rest/1.0 | Torrents, unrestrict, account | Per-user token | Apps, Server, Legacy |
| Real-Debrid OAuth | api.real-debrid.com/oauth/v2 | Device sign-in | Device flow | Apps |
| Torrentio | torrentio.strem.fun | Version search (with RD token in path) | RD token | Apps |
| Comet | comet.elfhosted.com | Version search | RD token in config | Apps |
| Custom Stremio add-ons | user-provided | Extra search | — | Apps |
| BestDebrid | bestdebrid.com | Host unlocking | Legacy access key | Apps via Legacy |
| Deepbrid, Debridr | deepbrid.com, debridr.com | Debrid | Env keys | Legacy |
| IPTV Xtream / M3U | user's provider | Channels, guide, replay, VOD | Per-user login or URL | Apps, Server |
| OMDb | www.omdbapi.com | Ratings, awards | Per-user key | Apps (not through `ProviderHttp`) |
| fanart.tv | webservice.fanart.tv, assets.fanart.tv | Logos, backdrops | Per-user key | Apps; Web shows images |
| TheTVDB v4 | api4.thetvdb.com | Missing episode data | Per-user key → token | Apps |
| TVmaze | api.tvmaze.com | Next episode | None | Apps |
| Watchmode | api.watchmode.com | Where to watch (US) | Per-user key | Apps |
| TasteDive | tastedive.com/api | Similar titles | Per-user key | Apps |
| Movie of the Night | api.movieofthenight.com/v4 | Streaming offers | Per-user key | Apps |
| OpenSubtitles | api.opensubtitles.com/api/v1 | Subtitles | Per-user key | Apps, Server |
| SubDL | api.subdl.com, dl.subdl.com | Subtitles fallback | Per-user key | Apps, Server |
| Google Translate (unofficial) | translate.googleapis.com | Subtitle translation | None | Apps |
| Wikipedia | {fr,en}.wikipedia.org | Saga summaries | None | Apps |
| AniList | graphql.anilist.co | Anime/manga lists, schedule | None | Apps, Server, account Worker |
| MangaDex | api.mangadex.org | Manga catalogue, chapters, page URL manifests (images load directly from MangaDex) | None | Apps, Server, account Worker |
| AnimeThemes | api.animethemes.moe | Openings/endings | None | Apps |
| Fandom | {wiki}.fandom.com | Wiki facts | None | Apps |
| AnimeFillerList | www.animefillerlist.com | Filler episodes | None | Apps |
| Studio Ghibli API | ghibliapi.vercel.app | Ghibli films | None | Apps |
| ARM, animeapi, Kitsu, SeaDex, AniSkip | arm.haglund.dev, animeapi.my.id, kitsu.app, releases.moe, api.aniskip.com | Anime ids, releases, skip times | None | Apps (Legacy too for ARM/AniSkip) |
| Fribb / manami lists | raw.githubusercontent.com, github.com | Offline anime id lists | None | Apps |
| IntroDB | api.introdb.app | Intro/credit times | None | Apps |
| TheIntroDB, SkipDB | api.theintrodb.org, api.skipdb.tv | Skip segments | Env key | Legacy |
| ESPN scoreboard | site.api.espn.com | Live scores | None | Apps, Server |
| Streamed (sports) | streamed.pk, embed.st via Legacy | Legacy sports events and streams; Streamed's homepage announces closure. | Legacy access key | Apps and legacy backend |
| iptv-org | iptv-org.github.io/api | Channel logos | None | Apps |
| YouTube | youtube.com, i.ytimg.com, youtube-nocookie.com | Trailers (yt-dlp on PC, NewPipe on TV, embed on Web) | None | Apps, Web |
| Wikidata, Apple TV, AlloCiné | query.wikidata.org, tv.apple.com, allocine.fr | Extra trailers | None | Apps |
| Cloudflare Access certs | `<team>.cloudflareaccess.com/cdn-cgi/access/certs` | JWT keys for the network gate and verified invitee e-mail | Team domain + audience; no management API token | Server |
| Cloudflare / Google DNS-over-HTTPS | 1.1.1.1, 8.8.8.8 | Catalogue DNS for selected sites (anime-sama, coflix, french-stream, kisskh) | None | Standalone apps, and the Ktor server since 2026-11-27 (owner's decision): the ISP's resolver blocks these hosts. Other hosts keep the system resolver. |
| Sokoul server | 127.0.0.1:25570 or LAN | Accounts, sync, vault | Session token | Apps, Web |
| Legacy backend | 127.0.0.1:25565 / :25566 / :25569 | Unported sites, sports, debrid tools, relays, watch party | Access key | Apps |
| AniProject backend | user-provided | Optional anime streams | — | Apps |

## Streaming sites and hosts (`sources/`)

Used by the server (`DefaultSources`, `Playback.kt:61`) and by the apps. Rights not established: see
`THREAT_MODEL.md` A4 and the source policy (Phase 3).

| Kind | Names (host) |
| --- | --- |
| Sites | PurStream (purstream.*), Coflix (coflix.*), FStream (french-stream.net), Wiflix (flemmix.co, fallback flemmix.rip; same-site redirects only), Omega (off: frenchcloud.cam expired in 2026), Cpasmal (cpasmal.rip), J1F (1jour1film1126b.shop by default, configurable), SwiftFlow (configured API; off when unconfigured), VoirDrama (voirdrama.to), AnimeSama (anime-sama.*, proxy.liyao.space), KissKH (kisskh.do catalogue API; kisskh.co is a mirror) |

Live audit 2026-11-27 (`:app:sitesAudit`, owner's PC, Belgian ISP): PurStream plays every title checked; VoirDrama plays through Voe, Vidmoly/voembed and Mail.ru. Coflix, FStream and KissKH were DNS-blocked by the ISP; with `CatalogueDns` on the server they are found again (Coflix and FStream play through Uqload, Voe, LuluStream, Fsvid and Vidzy; KissKH gives its framed player, and a direct HLS when its episode API accepts the request). Wiflix (search "bot shield", player tokens), Cpasmal (Cloudflare challenge, Turnstile players) and J1F (Cloudflare challenge on work pages) report `blocked`: Sokoul does not get past these gates.
| Embed hosts | Voe, Vidmoly (voembed.net), Sibnet, Mail.ru, Uqload, DoodStream, LuluStream, Veev, Vidara, SeekStreaming, Fsvid/Vidzy, VidHide (minochinos, dingtezuni, callistanise…), StreamWish (wishonly.site), Trakx/Kokoflix (French-Stream's dispatcher to the hosts above). Never extracted (captcha, fingerprinting or anti-debug gates): Filemoon/Byse, Netu (waaw), emmmmbed, XtremeStream, Multiup, listeamed. Gone: Darkibox, Vidoza. |
| Framed players (web client only, opened by the viewer's browser) | KissKH player (2ivdeo.buzz/kisskh/<episode id>), with its developer's permission (2026-11-27) |
| Legacy-only (blocked or dead on 2026-11-25) | Flemmix/Cinestream, Darkiworld |

Ktor's French Stream, PurStream, Wiflix, Omega, SwiftFlow, Cpasmal, J1F and Anime-Sama adapters are packaged in the native JVM server distribution. Unit tests cover parsing and request flows; production playback still needs live verification before clients stop using Legacy.

| Site | Key | Timeout | Retries | Cache | Media headers | When it fails |
| --- | --- | --- | --- | --- | --- | --- |
| VoirDrama | none (TMDB names through the server's key) | 15 s per call | none; search by French title, then original title when Latin, then `<title> <season>`/`<title>`; at most 6 drama pages read to match the season's date (±3 days) | season page 24 h (absent: 1 h; never cached when the site could not be read) | — (`Embed` links: Vidmoly/voembed.net, Mail.ru, Voe, resolved by `hosts/`) | films and unmatched seasons are `NotFound`; refused or failed answers are `blocked`/`network`/`timeout` |
| Mail.ru (host) | none | `PageFetcher` 10 s | none | none (signed address, `expire_at` about 2.5 h) | Referer `https://my.mail.ru/`, UA | `Removed` (404, `video_not_found`), `NotFound`, `HostChanged`: that link gives no media, the others still play |
| Trakx / Kokoflix (FStream's dispatchers trakx.lol, kokoflix.lol; host extractor, 2026-11-27, registration pending) | none | `PageFetcher` 10 s (the redirect, then the host's own extraction) | none; the player goes to the host that claims it, or to the host its path family names | none | the host's (DoodStream, Voe…) | `Removed` (the dispatcher's "No video found"/"Video unavailable" text, 404), `Network` (its 500), `Unsupported` (a host Sokoul does not read, e.g. Filemoon, Netu): that link gives no media, the others still play |
| VidHide (host; callistanise.com, minochinos.com, dingtezuni.com, vidhideplus.com, filelions.to…; 2026-11-27, registration pending) | none | `PageFetcher` 10 s | none | none (the `hls2` master carries the caller's network and a 36 h lifetime) | Referer/Origin = the final VidHide origin, UA | `Removed` ("no longer available", 404), `Blocked` ("embed restricted for this domain"), `NotFound`: that link gives no media, the others still play |
| Filemoon (host; filemoon.*, bysebuho.com, n1mwq.org; 2026-11-27, registration pending) | — | no request | — | — | — | always `Unsupported`: its player needs a browser fingerprint attestation, a proof-of-work and an image check, which Sokoul does not pass |
| PurStream | none | 12 s per call | the status page's API, then once the known API (`api.purstream.id`) when it cannot be reached | API host 5 min; work id 24 h (absent: 1 h) | Referer = the site of the day, User-Agent = a browser's (its CDN `free.finepulfe.xyz` answers 403 to curl/okhttp/Lavf agents, checked 2026-11-27) | the source is left out of the versions (`blocked`, `network`, `timeout`); the status page may only name `purstream.*` over https |
| SwiftFlow | server (`SOKOUL_SWIFTFLOW_BASE_URL`, `SOKOUL_SWIFTFLOW_API_KEY`, https only) | 10 s | none; redirects not followed (`host_changed`) | each title's answer 1 h, absent too (partner limit 1000 req/min) | — (partner player page, `Embed`) | unconfigured = no such work, no request; a refusal is `blocked` |

## How video reaches each client

| Client | Path |
| --- | --- |
| Web at home | Through the PC server's `StreamRelay` (`/api/stream/<id>/…`), remuxed with ffmpeg for Safari when needed |
| Account cloud | Catalogue, history and My List. Movie and episode playback is available on the devices or home PC. |
| PC (libVLC) | Direct URL; `LocalMediaRelay` on 127.0.0.1 when headers are needed; Legacy relays for legacy sources |
| Android (Media3) | Direct URL with headers; curl-impersonate for Fsvid/Vidzy; Legacy relays |
