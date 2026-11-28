# Web client online: browse Sokoul in a browser with the PC off

## Why

The owner asked (2026-11-26) why only accounts moved online. With the PC off, the TV and tablet apps keep working
(they read TMDB and play by themselves), but the web client at `sokoul.example` is the PC server and goes dark.

## What changes

- The account cloud (`account.sokoul.example`, Worker + D1, free plan) serves the web client (`web/`) as static
  files, behind the same Cloudflare Access rule.
- The Worker answers the web client's catalogue calls (`/api/catalog/*`) with the same JSON shapes as the PC server,
  from TMDB, with one shared catalogue key (Worker secret `TMDB_KEY`; TMDB's non-commercial terms, attribution kept on
  the credits page). Continue watching and "Because you watched" come from the account's synced resume points.
- The page plans (rows, moods, platforms, studios, genres) are exported from the Kotlin `PagePlans` into
  `cloud/src/plans.json` by a Gradle task, so the web and the apps never drift.
- In cloud mode the web client signs in through Access (`/web/session`), hides what needs the PC (live TV, sports,
  key loans, passphrase forms) and, instead of Play, says where to watch: the TV or tablet app, or the PC when on.

## Not in this change

- Playback in the browser from the cloud. Checked 2026-11-26: Real-Debrid's API sends no CORS headers (a browser
  cannot read it), and unlocking from Cloudflare would put a second IP on the member's Real-Debrid account. Video
  through Cloudflare is also against its terms (THREAT_MODEL S10).
- Streaming sites, IPTV, sports: they stay on the devices and the PC.
- Lot 2 in this change: anime (AniList), manga catalogue and chapter reader (MangaDex), curated saga pages,
  anime airing calendar and release calendar. Manga chapter pages remain fetched directly by the browser from
  MangaDex's public image hosts; the Worker returns only validated HTTPS page URLs and never proxies image bytes.
- The Worker does not query streaming sources, resolve playback, or fetch video. Manga availability and content
  remain subject to MangaDex's own service rules and its content-rating filters.
- Paid plans: none.
