# Proposal

## Why

On 2026-11-23 the owner tested the tablet and found the product unfinished:
- Held upright, every page except four (home rows, search, settings, title) still drew a 1920-dp frame squeezed into 1600 px: the bar, TV, Sport, collections and the player read 17 % smaller than on the TV. The navigation bar was a TV capsule that hides and only comes back with a remote's Up key, which a tablet has not.
- The TV page was empty although the owner has an IPTV subscription (it was never added on the tablet).
- The TV control row is a strip of same-size capsules above the guide; several duplicate the navigation bar (Sport) or make sense only in the grid (Tonight, Tomorrow), and in portrait it runs off the screen. Channel rows cut every title.
- The Sport page reads ESPN scoreboards but guesses the broadcaster ("Usually on Canal+") and never says which of the owner's channels shows the match, although the provider's guide has 237 699 programmes. A match opens a sources panel and nothing else: no timeline, line-ups, stats or table.

## What Changes

- **Tablet scale:** a tablet held upright takes the upright density (1120 dp across) at the root, not page by page. Its bar stays on screen; upright, the sections move to a bottom tab bar sized for a tablet, above the system gesture inset. (Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.)
- **Live TV, immersive:** the channel playing fills the top of the page (full width upright, the right two thirds sideways) with its information over it. One control line: the group (a horizontal row of group chips upright), Direct | Guide, search, and a "More" menu for recordings, My TV and TV settings. Now / Tonight / Tomorrow appear only in the Guide view. Sport leaves the row (it is a tab). Channel rows: logo, title on its own line, "channel · time left" under it with a thin progress line; the next programme only when the width allows.
- **Sport, deeper:**
  - Where to watch: the owner's channels whose guide shows the match (both clubs named in a programme title within the match window, after Teamarr's EPG matching), first; Sokoul servers next; the usual French broadcaster only as a last hint.
  - A match page from ESPN's summary: key events (goals with minute and scorer, cards), line-ups with formation, team stats, the league table, the last five results.
  - "On your channels now": live sports programmes found in the guide, even for sports ESPN does not cover.

## Capabilities

### New Capabilities
- `tablet-scale`: one scale and one navigation model for a tablet held upright.
- `live-tv`: the immersive TV page and its controls.
- `sport`: matches, where to watch them from the owner's own guide, and the match page.

## Impact

`ui/ScaledRoot.kt`, `shell/NavShell.kt`, `tv/MainActivity.kt`, `live/TvScreen.kt`, `live/TvDirectList.kt`, `live/sport/*`, `desktop/data/DesktopDb.kt` (programme search over a window). No stored setting changes key or value.

## Sources

- ESPN site API (undocumented, stable): `/apis/site/v2/sports/{sport}/{league}/scoreboard?dates=YYYYMMDD` (one day per call; ranges answer 400) and `/summary?event=` (keyEvents, rosters, boxscore, standings, lastFiveGames), checked 2026-11-23.
- Teamarr, EPG program matching: https://pharaoh-labs.github.io/teamarr/guide/epg-matching.html
- TheSportsDB v1 `lookuptv.php` (TV broadcasts per event, free key 123): https://www.thesportsdb.com/documentation — kept as a later fallback.
