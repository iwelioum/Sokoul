# Sports Center — audit (2026-11-28)

The audit behind the OpenSpec change `openspec/changes/sports-center`. It covers what Sokoul already has, the
providers, and the GitHub projects the owner pointed to, sorted by licence.

## What Sokoul already has

| Piece | Where | What it does | Kept as |
|---|---|---|---|
| ESPN scoreboard | `core/.../iptv/data/net/SportScores.kt` | 8 leagues (Ligue 1, PL, UCL, UEL, LaLiga, Serie A, Bundesliga, NBA), yesterday → D+2, 60 s cache, usual French broadcasters | The list feed of the Sports Home |
| Guide matching | `app/.../live/sport/SportGuideMatch.kt` | A programme during the match whose title names both clubs | The base of `ChannelMatcher` |
| Sports Home | `app/.../live/sport/SportHome.kt` | Hero, live/today/results/tomorrow rows, channels on air, competitions | Unchanged layout; cards now open the Match Center |
| Where to watch | `SportHome.kt` (`WhereToWatch`) | The guide's channels, the usual broadcaster, the Sokoul servers (Mainapi) | Reached from the Match Center |
| Sokoul servers | `app/.../live/SportsSources.kt`, `core/.../net/SportsClient.kt` | The Mainapi sports events and their servers | Unchanged |
| Tests | `SportScoresTest`, `SportGuideMatchTest`, `SportsSourcesTest` | Parsing and matching | Kept, extended |

Missing before this change: a model with provenance, match details (events, lineups, statistics, history), a cache
and failure policy per provider, a confidence for a channel, manual association, and spoiler-free mode.

## Providers

| Provider | Access | Limits | Gives | Decision |
|---|---|---|---|---|
| ESPN `site.api.espn.com` | No key, public | Unpublished; polite use, cache | Scoreboard, summary (key events, rosters, box score, head-to-head, last five, standings, news), broadcasts (US) | **Phase 1** provider, from the device |
| TheSportsDB | Key | Test key "3" answers 403 (2026-11-28); "123" is truncated; Patreon key for real use | Fixtures, teams, badges, TV listings by country | Phase 3, server side, only with a paid key |
| football-data.org | Token | Free tier 10 req/min, 12 competitions | Fixtures, standings, scorers | Phase 3, server side, token never on a device |
| API-Football (api-sports) | Key | Free tier 100 req/day | Fixtures, events, lineups, statistics, odds | Phase 3, server side, quota counted by the engine |
| ScoreBat | Token | Embed only | Highlights player embeds | Phase 5, embed only, never downloaded or re-hosted |
| Highlightly | Key | Embed only | Highlights | Phase 5, same rule |

Keys and tokens live on the owner's Sokoul server, never in the apps, logs, URLs shown, crash reports or fixtures.

## GitHub projects

No code is copied. A project is only a source of ideas unless its licence allows reuse, and even then Sokoul
re-implements it in its own code.

| Project | Licence | Taken |
|---|---|---|
| rebeliptv/iptv | None stated (all rights reserved) | Ideas only: a match page before/during/after, "match my video" delay |
| clubTivi | Apache-2.0 | Idea: graded EPG matching (exact id, name, title tokens, time); re-implemented as `ChannelMatcher` |
| Teamarr (EPG matching guide) | Documentation | Idea already used by `SportGuideMatch`: a generic title is not proof |
| Other repositories in the owner's list | GPL or no licence, prototypes | Ideas only; no code, no assets |

Not done, by rule: no DRM bypass, no scraping of paid streams, no automatic installation of third-party projects, no
statistic or result that a provider did not give.
