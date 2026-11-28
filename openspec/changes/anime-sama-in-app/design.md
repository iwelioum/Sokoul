## Context

The server path (`API/Mainapi/routes/animeSama.js`, `services/animeSamaCatalog.js`) searches `template-php/defaut/fetch.php`, reads `panneauAnime("name","saisonN/vostfr")` cards, fetches each season page per language (`languesDispo`), reads `epsN` arrays and `epsMeta`, and resolves `lien:<id>` references with `GET /api/lien.php?j=<epsJeton>&l=<id>` (same-origin fetch headers and the page's session cookie). Checked 2026-11-18 from this PC: the system DNS answers a blocking address for `anime-sama.to`; through Cloudflare DNS over HTTPS the catalogue page answers 200 with 7 season cards, and a season page holds `eps1..3`, `epsMeta`, `epsJeton`, `languesDispo`. The local extractor's host patterns cover the hosts seen (ansembed, derricknationtop, uqload, vidmoly, sibnet).

## Goals / Non-Goals

**Goals:** anime VF and VOSTFR from Anime-Sama with the Sokoul server off, on PC and TV; same matching (names, seasons, absolute episodes) as today.
**Non-Goals:** replacing the server path; the server's proxy relay and VIP extraction; other web sources.

## Decisions

- D1. Same JSON shape as the server's `/anime/search` answer (works with `name`, `alternative_names`, `seasons[].name/number/episodes[].streaming_links[].language/players`, `extractionStatus`), so `AnimeSamaParse.target` and `links` are reused unchanged. Direct players carry no relay URL: `links(allowLocal = true)` turns them into local extraction links, as it already does for unresolved server players.
- D2. Fallback only: the direct client runs when the server lookup is unavailable (connection refused, timeout, HTTP error). With the server up nothing changes (no double requests, no new ranking).
- D3. Secure DNS for `anime-sama.*` only: DNS-over-HTTPS JSON (`https://1.1.1.1/dns-query`, then `https://8.8.8.8/resolve`), A records only, private/loopback/link-local answers refused, answers cached for their TTL (at least 60 s).
- D4. Episode counts for absolute numbering come from the first declared language page of each numbered season, fetched at most four at a time; the episode's other language pages and reference resolution only for the episode played.
- D5. Catalogue answers are kept in memory for 30 minutes per name; player references are resolved each time (tokens expire after about a day; the URLs they give may expire sooner).

## Risks / Trade-offs

- The site's markup changes: parsing mirrors the server's tested rules and the same fixtures; failures leave Anime-Sama empty, as today when the server is down.
- Scraping a third-party site from the viewer's own connection: the same requests the server already makes, at the viewer's request only (no prefetch).
