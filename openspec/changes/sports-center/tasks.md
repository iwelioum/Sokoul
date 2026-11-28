# Tasks

## Phase 0 — Audit and decisions

- [x] 0.1 Audit the checked-in Sport implementation and identify the existing OpenSpec change. Check: source inspection and `git status`; report code facts separately from device verification.
- [ ] 0.2 Confirm the licence/terms, data coverage, attribution and quota for each provider before enabling it. Check: official provider pages recorded in `docs/providers/API_INVENTORY.md` and `PROVIDER_COMPLIANCE.md`.
- [ ] 0.3 Decide whether the shared instance uses the owner's football-data.org key; configure it only through the server secret mechanism. Check: server configuration contains a redacted status only; no key appears in source, client, URL or logs.
- [ ] 0.4 Resolve OpenSpec versioning with the repository's normal Git workflow. Check: `git check-ignore openspec/changes/sports-center/proposal.md` returns no ignore rule.

## Phase 1 — Match Center and screen evidence

- [x] 1.1 Define explicit pre-match, live, finished and unavailable presentation states; do not infer a postponement from an unknown status. Check: `SportMatchCenterTest` (5/5); `:app:renderScreens -PrenderMode=panels`, inspected before/live/finished fixtures at 1920×1080 and 1280×720.
- [ ] 1.2 Build the Match Center with score, clock/timeline, lineups, statistics, table/form context and Where to watch, each gated by data availability and spoiler policy. Check: targeted UI tests and rendered states.
- [ ] 1.3 Ensure Match Center works with D-pad/Back, mouse/keyboard and touch where supported. Check: input tests and form-factor renders.
  - [x] PC Escape closes Match Center and stays on Sport even when there are no focusable channel/server rows. Check: `SportMatchCenterTest` 6/6; rebuilt desktop app opened the upcoming Betis–Rayo Match Center from live ESPN data, Escape returned to Sport; screenshots `renders/live/sport-focus-final-match-center.png` and `sport-focus-final-back.png` (2026-11-28).
  - [ ] Verify D-pad and touch/back behavior on TV and tablet/phone; PC mouse path also remains to check.
- [ ] 1.4 Inspect Match Center on TV and PC before/during/after using clearly labelled fixtures or verified live data. Check: dated screenshots and device/app version in the task record.

## Phase 2 — One model and configurable competitions

- [x] 2.1 Introduce the provenance-aware `SportEvent` model and migrate Sport home, Match Center, EPG matching and server responses from `SportMatch`. Check: `SportMatchCenterTest` 5/5, `SportScoresTest` 5/5, `SportGuideMatchTest` 2/2, `SportScoreWireTest` 1/1; app and server compile through their test tasks.
- [ ] 2.2 Add competition catalogue and per-profile selection, including French Cup, Ligue 2, Top 14 and F1 only where an approved provider has verified coverage. Check: adapter fixture tests and settings tests.
  - [x] Persist selected currently supported ESPN competitions per profile, expose them in Live TV settings and filter Sport rows; keep at least one selected. Check: `SettingsTest.sportCompetitionChoicesAreStoredPerProfileAndNeverEmpty`, `SettingsSearchTest` (all indexed rows visible, IDs unique), `SportMatchCenterTest`.
    - [x] Direct PC app check (2026-11-28): settings displayed in French; disabling LaLiga changed the actual live-data hero from Betis–Rayo to Frosinone–Parma (Serie A); re-enabling restored Betis–Rayo. Selection restored to all competitions. Screenshots `renders/live/sport-final-settings.png`, `sport-direct-filtered-no-laliga.png`, `sport-live-restored.png`.
  - [ ] Add French Cup, Ligue 2, Top 14 and F1 after provider coverage and terms are verified; do not infer coverage from the current catalog.
- [ ] 2.3 Make score, clock, broadcast and event provenance visible at the appropriate detail level. Check: parser/model tests and Sport renders.
  - [x] Show available event provenance in Match Center with provider, retrieval time and explicit freshness state (including unknown). Check: `SportMatchCenterTest` 7/7; rebuilt Windows desktop app displayed live ESPN data for Betis–Rayo, retrieval at 13:55 and “Fraîcheur non confirmée”; Escape returned to Sport (`section=sports`). Screenshot: `renders/live/sport-provenance-final-match-center.png` (2026-11-28).

## Phase 3 — Server-owned providers

- [ ] 3.1 Add authenticated `/api/sport/*` routes on the native Sokoul server with bounded shared cache, request limits, stale-data behavior and provider kill switches. Check: route, cache and security tests.
- [ ] 3.2 Route the app through Sokoul first; use a direct fallback only for an explicitly client-approved provider. Check: fake transport order tests and key-leak tests.
- [ ] 3.3 Add football-data.org only after Phase 0 decisions, with server-only key and visible attribution. Check: parser/route tests, redacted config check, credits screen render.
- [ ] 3.4 Add country-aware TheSportsDB TV schedules only after a paid entitlement is explicitly approved and configured; free/no-key mode must stay available. Check: provider access/limit tests; no payment or plan change by automation.

## Phase 4 — Match overlay during IPTV playback

- [ ] 4.1 Add an opt-in score/clock overlay linked to a selected match and current live channel, respecting anti-spoiler. Check: playback UI tests and renders.
- [ ] 4.2 Add a bounded manual “Caler sur ma vidéo” offset that shifts overlay timing only and never seeks or changes the stream. Check: offset math, session reset and player-control tests.
- [ ] 4.3 Confirm overlay can be hidden and core playback remains usable with remote, mouse and touch. Check: input tests on applicable devices.

## Phase 5 — Official video summaries

- [ ] 5.1 Add a server-side ScoreBat feed adapter only when a token is configured; keep the token out of app traffic and logs. Check: config, route and key-redaction tests.
- [ ] 5.2 Load a provider-supplied embed only after selection, with host validation and clear unavailable state. Check: allow-list tests, web/player render and license review.

## Phase 6 — Profile personalization

- [ ] 6.1 Sync teams and competitions favourites per profile and build their home rows. Check: sync isolation tests and UI tests for two profiles.
- [ ] 6.2 Add opt-in kickoff reminders using neutral anti-spoiler text and existing notification conventions. Check: timezone, scheduling, cancellation and spoiler-text tests.
- [ ] 6.3 Add team/player pages only for fields covered by approved provider terms and API quotas. Check: provider fixture tests, credits/attribution review and renders.

## Phase 7 — Device, security and rights review

- [ ] 7.1 Verify TV, tablet, phone and PC layouts and D-pad/mouse/touch paths. Check: screenshots/device matrix with actual hardware and build identifiers.
- [ ] 7.2 Review route authentication, response schemas, key redaction, rate limits, cache partitioning and provider kill switches. Check: security tests and updated `docs/security/THREAT_MODEL.md`.
- [ ] 7.3 Review provider terms, attribution and embedded player restrictions. Check: updated `docs/providers/API_INVENTORY.md` and `PROVIDER_COMPLIANCE.md`.
- [ ] 7.4 Retire the legacy sports score/stream path only after replacement acceptance and an explicit provider-policy decision. Check: legacy disabled in config, route tests, LAN port check and server health check.

## State check 2026-11-28 (code read, no device run)

- The merge of 2026-11-28 (`0adcb54`) kept the branch's sport model (`SportEvent`, `SportProviderEngine`) and dropped
  `SportMatchCenterTest` and `SportScoreWireTest`, which tested the other model: the checks quoted in 1.1, 1.3 and 2.1
  name tests that no longer exist. Today's sport tests: `EspnSummaryParserTest`, `SportProviderEngineTest`,
  `SpoilerPolicyTest`, `ScoreTimelineTest`, `FavouriteTeamsTest`, `TeamSheetParseTest`, `Formula1ParseTest`,
  `SportScoresTest`, `SportGuideMatchTest`, `SportsSourcesTest` (all pass). The Match Center screen has no UI test.
- 1.2: `MatchCenterScreen` shows score, key events, statistics, line-ups and table from the ESPN summary, "Où regarder",
  a reminder and "Caler sur ma vidéo"; still unchecked until rendered states are inspected.
- 4.1/4.2: `SportScoreOverlay` with `ScoreTimeline` (delay choice, a goal shown only once the delay has passed,
  `ScoreTimelineTest`); session reset and player controls still to test.
- 5.1: ScoreBat is only in the provider registry and the key cards (`Providers.kt`, `ServiceCheck`); no server feed
  adapter yet.
- 6.1: followed teams are stored per profile (`FavouriteTeams`, setting `sport.teams.<profile>`) but not synced.
- 6.2: the Match Center sets the Live TV channel reminder (`Reminders`); no kick-off reminder of its own.
- 3.x: the native server has no `/api/sport/*` route; the apps still read sport from the legacy backend.
