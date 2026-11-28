# Design

## Shapes

The Worker reproduces the PC server's bodies (`Catalog.kt`, `Editorial.kt`): `CatalogItem`, `CatalogRow`,
`SearchBody`, `TitleBody`, `SeasonBody`, `PersonBody`, `BrowseBody`, `ShelfPlan`, `ShelfPage`, `BrandTiles`. The web
client keeps one code path; `cloud/test` asserts the shapes on recorded TMDB answers.

## Plans

`PagePlans`, `Mood`, `Platform`, `Studio`, `RowQueries` live in Kotlin and drive the apps. A Gradle task
(`:server:exportPlans`) writes `cloud/src/plans.json`: per section and language, the shelf plans; per titles row and
per filter (mood, genre, platform, studio), the TMDB request (path, parameters, keyword names to resolve). A test
fails when the file is stale.

## Limits (free plan)

The free plan has a 10 ms CPU and 50-subrequest limit per request. Cache reads and writes count as subrequests.
The followed-news batch makes at most 40 outbound requests and skips the cache. Other shared metadata can use
`caches.default` for six hours where available. The adapter falls back to TMDB when Cache API is unavailable,
which Cloudflare documents for Workers fronted by Access. Free-text searches go straight to TMDB.

## Sign-in

The assembled shell declares cloud mode even when `/health` cannot answer; `/health` also reports
`service: sokoul-cloud`. The web client uses `POST /web/session` (Access) before using a stored
browser token. The Worker reuses the token only if it belongs to the verified Access account and is a browser
session. The site and `/console/` share the browser session. Sign-out revokes it and opens the Access logout path.

## Privacy

The TMDB API Read Access Token stays in the Worker secret and is sent in the Authorization header to the
fixed TMDB host. Requests to TMDB carry titles searched and ids, as on the PC. Search text is excluded from the shared cache.

## Lot 2: animation, manga and editorial routes

Port the existing server's AniList and MangaDex adapters (`WebAnimation`) to fixed HTTPS provider hosts. The Worker
accepts only bounded ids, page numbers, media kinds and chapter UUIDs, applies MangaDex safe/suggestive filters, limits
response bytes and pagination, rejects redirects, and maps only approved AniList and MangaDex image hosts. It returns
metadata, chapter identifiers and validated direct image URLs. Manga images load from MangaDex in the member's browser;
the Worker never relays image bytes. MangaDex chapter responses include scanlation-group attribution; the owner's
public `MANGADEX_BLOCKED_GROUPS` list suppresses groups after removal requests. AniList/MangaDex failures use stable
optional-provider errors and do not break the rest of the catalogue. AniList queries are on-demand UI requests, with
short isolate caching for non-search queries and no bulk list download.

The curated saga list and detail pages use the existing `collections` route family and the existing TMDB shared key.
The anime section uses exported `PagePlans`; its AniList rows, genre links, manga tool, and schedule are served by
the Worker. The release calendar remains TMDB metadata. No new provider, provider key, D1 personal-data field, or
playback path is introduced.
