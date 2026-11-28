Use the existing authenticated `GET /api/sports/scores` endpoint on both hosts, with one reply shape (`SportScoreBody`:
`title`, `league`, `start` in epoch ms, `state`, `clock`, `homeScore`/`awayScore` as strings, `broadcasters`,
`usualBroadcasts`, `provenance`). The Worker (`cloud/src/football.ts`) reads the fixed OpenFootball `fr.1` and `fr.2`
season files (CC0), caches them for an hour at the edge, converts Paris kick-off times to UTC and keeps three days back
to two weeks ahead. It has no broadcaster data and sends `broadcasters: []`. The home server supplies ESPN scores and
broadcaster hints. Hide results until requested and keep the choice scoped to the profile.
