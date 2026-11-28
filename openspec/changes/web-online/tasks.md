# Tasks

1. [x] Export the page plans from Kotlin to `cloud/src/plans.json`. Three PlanExportTest tests pass.
2. [ ] Worker catalogue lot 1: home, shelves, details, artwork, seasons, search, people, browse, TMDB collections,
       brand tiles, upcoming and followed news are implemented and tested. The optional edge cache works in tests;
       production cache behaviour behind Access remains open. Direct TMDB fetch is the fallback.
3. [x] Serve `web/` from the Worker and the account console from `/console/`. Verified Worker routing, deep links,
       separate CSP, and build output with Wrangler locally and `deploy --dry-run`.
4. [x] Web client cloud mode: Access sign-in and token revalidation, hide PC-only screens, and show where to watch.
       Verified in Chrome with D1 and a test Access issuer and fixture TMDB responses.
5. [x] `TMDB_KEY` set from the owner's keys file (never printed) and deployed on the owner's request (2026-11-26).
6. [ ] Production 2026-11-26: signed in through Access in the owner's Chrome, home with real TMDB rows (118
       posters), resume and followed titles, Matrix title page; Play shows where to watch with no /api/play call.
       Left: the same check with the PC switched off.
       Earlier: Chrome against the local Worker at 1280 and 390 px made no calls to the PC server or playback endpoints.
       Independent JUDGE review closed the browser issues. Production sign-in, real TMDB browsing and PC-off
       acceptance remain open. Signed-in local Worker routes now return valid typed AniList anime and manga results.
7. [x] Lot 2 routes: anime shelves and genres, manga search/details/chapters, saga list/details, release calendar and
       AniList airing schedule. MangaDex image hosts and all scanlation groups are validated/credited; if any co-author
       is blocked, the chapter is omitted. Page URLs are returned with no media proxy.
8. [x] Lot 2 web access: anime/manga/collection/calendar routes are enabled; PC-only playback remains blocked.
9. [x] Lot 2 tests: Worker fixtures cover provider failures, id bounds, multi-group attribution and removal, and
       MangaDex URL hosts; prior account tests cover data isolation. `npm test` passes; Chrome checked anime, manga,
       chapter reader, calendar and saga journeys with fixtures. Signed-in Wrangler local routes returned live AniList
       anime and manga results; a direct MangaDex search returned its API shape. Production provider access and
       Access cache behaviour remain open.