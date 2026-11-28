# Tasks

- [x] 0.1 One title per row in the apps, the server plan and the web (403d7fa).
- [ ] 0.2 Translate the 82 section titles (RowBook `"en" to "tagline"` pairs are not L() calls, so the 7 other
  languages show them in English; pre-existing).
- [x] 1.1 Tokens and type: web CSS variables generated from theme/Theme.kt (colours, Type sizes, Metrics) with the
  same scale rule as the apps. Check: side-by-side home. (2026-11-26) `--u` = one dp: 1920 frame on a computer (floor
  0.6 px), 640 dp across a phone's short side, 1120 dp across an upright tablet (ScaledRoot). Palette, Type (RowTitle 31
  Bold, Button 28, Meta 24, Body 22), Metrics (margin 80, gap 40, card 260×389 corner 20, buttons 66, focus ×1.10/×1.12).
  Improvement: phone margin 30 dp (~20 px, DESIGN.md's phone frame) instead of the app's 80, posters 200 dp, so a row
  shows ~3 posters. App renders now read the owner's saved keys read-only (RenderScreens.ownerKeys): before, every
  catalogue render was black (no local.properties on this PC).
  Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/default/home_top_1080.png` vs `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r1/tv-home.png`.
- [x] 1.2 Navigation bar identical to NavShell (avatar, sections in the menu behind the icon, search). Check: screenshots.
  (2026-11-26) Two discs (68, 35 % black) at 26/46, menu left, search right; the glass menu (560, corner 40, 14 padding):
  profile + "Changer de profil", hairline, the eight pages with NavIcons.kt glyphs (ported as SVG) and a check on the
  current one, hairline, Réglages. Veil (150, black) once scrolled; the bar leaves going down, comes back going up.
  A title page has the back arrow alone, as the app. Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r1/tv-home_menu.png`, `iphone-home_menu.png`.
- [x] 1.3 Hero, rows and cards (Poster, Landscape, Square, Top10 numerals, See all) identical to ui/Cards.kt. Check.
  (2026-11-26) Hero = HeroInfo (PRÉSENTE + studio logos, logo with dark halo, tagline with dash, stars/year/length/
  "Finit à"/languages, "Réalisé par", "Aussi sur", kind+genre pills+rating badge, 3-line summary + LIRE LA SUITE, Reveal
  70 ms) + PlayCard / labelled round buttons (+, i, ›) + dots pill; screen-tall, text at 9 % from the foot, the app's two
  shades. Rows: one heading (Bold 31, grey, white while in use), no text under cards, textless poster + logo (new
  server `/api/catalog/artwork`), caption on hover, Top 10 numerals inside the card, See All card, Landscape/Square
  SmartLandscape, mood/genre/platform (TMDB logos, new `/api/catalog/brand-tiles`)/studio/saga/tool tiles, Continue
  LandscapeCard. Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/default/home_rows_1080.png` vs `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r1/tv-home_scroll1100.png`,
  `iphone-home.png`, `iphone-home_scroll1100.png`. Improvement on phone: hero text uses the width, buttons wrap.
  Rows that repeat the same list: on the owner's data "Pour vous" (for-you) showed the same six titles in the same
  order as "Top 10 films" (`home_rows_1080.png`), flagged for the plan (core/RowBook), not changed here.
  Not matched: saga tiles have no backdrop on the web (the server's collection list carries only the logo).
- [x] 1.4 Title page identical to title/TitleScreen + HeroDetails (logo, metadata line, buttons, episodes, cast). Check.
  (2026-11-26) The "full" state of the app (no TV neighbours card): same HeroInfo, PlayCard (Prochainement / Au cinéma
  le …, Reprendre S1 · É3 / Reste …, S1 E1), Recommencer, Ma liste, Me prévenir, À propos (scrolls to Détails),
  Bande-annonce, the "Collection …" pill; then season pills + EpisodeCards (410×230, text under), Bandes-annonces
  (448×252, VO/VF), Distribution et équipe technique (260 circles), Si vous avez aimé, Détails (synopsis + two fact
  columns). Server title now sends tagline, brands, spoken languages, season count, director, clean backdrop; CSP
  allows i.ytimg.com thumbnails. Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/default/title_full_1080.png` vs
  `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r1/tv-title_movie_1003596.png`, `tv-title_movie_1003596_scroll1000.png`, `tv-title_tv_1428_scroll1000.png`,
  `iphone-title_tv_1428.png`.
  App bugs fixed (obvious): "1 saisons" → "1 saison" (HeroDetails.Facts); on a phone held upright the hero text was
  49 % wide (buttons cut, genre pills squeezed, rating one digit per line, `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/phone/phone_portrait_movies.png`):
  it now takes the width and the pills wrap (`%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/phone2/phone_portrait_movies.png`). Still open in the app: the
  hero button row does not wrap on a phone (the 4th button is cut); the phone search page squeezes "Explorer" into a
  one-letter column (`%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/phone/phone_portrait_search.png`).
- [x] 1.5 Player chrome identical to playback/ui (overlay, timeline, versions/audio/subtitles panels). Check.
  (2026-11-26) Native controls replaced by PlayerScreen.Overlay: back arrow; at the foot the title's logo (or name 52),
  the episode (RowTitle), the version's badges (language/origin outlined, quality filled), the 14-tall timeline (22 in
  use, white part seen) with "0:12" and "-1:58:07 · Finit à 21:40", then 64 circles (−10 s, play/pause, +10 s, next
  episode) and on the right versions, subtitles, audio, full screen; names under a control on hover/focus; each menu a
  glass popover bottom right above the row (520 wide). A tap shows/hides the chrome. With no version found, only the
  message, the title and back show. Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r2/tv-play_movie_27205_wait.png`,
  `iphone-play_tv_1428_1_1_wait.png` (headless Edge has no codec: the picture stays black there).
- [x] 1.6 Live TV, search, settings, Sources et clés, account. Check.
  (2026-11-26) Search: the query in 56 Display over a line, the kinds as 66 pills in a pale capsule, Explorer as a grid
  of tall genre tiles, results as 560×160 plates (poster, title, "Film · 2021") — `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r2/tv-search.png`,
  `iphone-search_q_dune.png`. Settings: SettingsScreen's two columns on the graphite canvas — "Réglages" 64, groups
  "POUR CE PROFIL / POUR CET APPAREIL" with icons, the chosen one white; the page in a dark plate (corner 40) under
  "Réglages › Lecture", rows name left / value or switch right (the apps' switch) — `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/renders/settings/settings_playback.png`
  vs `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r2/tv-settings_playback.png`; on a phone the list, then the page alone (`iphone-settings_playback.png`).
  Sources et clés: title 64, section heads 46, cards corner 28, white with focus, as `renders/sources-page_page_fr.png`.
  Account and Live TV: the page title and the kind pills only (the test account has no IPTV: only the "needs key"
  state could be seen, `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/r2/tv-tv.png`); the TV guide itself is not compared (no data on the test server).
- [x] 2.1 Robustness pass (break-ui): empty, long, failing, offline. Check: screenshots of each state.
  (2026-11-26) `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/break.mjs` replaces API answers at the network boundary (real server, real page):
  worst (100-character titles, "Up", no artwork anywhere, a 1-item row, an empty row, a 502 row, a 2-line mood name, a
  title with no logo/backdrop, 4 genres, a 31-character rating, a 60-character studio), failing (500), offline,
  slow (8 s), empty (no rows, no results). Shots in `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/b1/` (before) and `b2/` (after).
  Broken → fixed: a page with no hero drew "Accueil" under the menu icon (no padding); titles drawn over cards with no
  artwork overflowed the card and ran under the Top 10 numeral (now 4 lines / 3 on wide cards, hyphenated, below the
  numeral); a "See all" page opened without `?label=` was called "Accueil" (now takes the row's name from the plan);
  the player showed a timeline and buttons with no version found; ungated `:hover` rules (sticky on touch).
  Held up: failing and offline rows/pages (plain sentence + Réessayer), loading shapes while slow, empty search,
  1-item and empty rows hidden as in the app (MIN_ITEMS), long mood/brand/director names (ellipsis), long rating badge.
  Decision kept: a hero title without logo is cut at 2 lines (3 on a phone), as the app's TitleLogo fallback.
- [ ] 2.2 iPhone pass (mobile-native): safe areas, standalone, 100dvh, inputs, tap. Check: on the owner's iPhone.
  (2026-11-26, code + emulation done; the real-iPhone check stays open for the owner) Checked: viewport-fit=cover with
  every fixed surface padded by env(safe-area-*) (bar, hero, title page, player top and foot, settings, rows' foot),
  standalone manifest + black-translucent status bar, hero min-height 100svh, menus/panels 100dvh, inputs ≥ 16 px
  (search field, settings selects, fields), tap highlight off, touch-action manipulation, every :hover behind
  (hover: hover) and (pointer: fine), overscroll none on the page and contain in rows/menus, and
  interactive-widget=resizes-content added. Phone hero scrim darkened at the top so "PRÉSENTE" reads over a bright
  sky; a phone held sideways keeps a 62 % text column so the buttons stay on the first screen.
  Shots: `%USERPROFILE%/.claude/jobs/50ad6e3f/tmp/shots/m1/se-home.png` (375×667), `land-home.png` (932×430), `land-home_menu.png`.
  For the owner on the iPhone: add to Home Screen and check the bar under the notch, the player's foot above the
  home indicator, the keyboard on Recherche, and a tap on a card (no grey flash, no stuck zoom).
- [x] 3.1 Full tests once at the end, then commit and report. (2026-11-26) `:core:test :server:test :app:test`, one
  Gradle process (the test server stopped meanwhile): BUILD SUCCESSFUL. Commits a5e659a, d044453, 4880546, 08c4d52,
  b7f0839.
