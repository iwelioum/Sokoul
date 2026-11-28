# Proposal: Sport as a personal live companion

## Why

The Sport page currently combines an ESPN scoreboard, the viewer's IPTV guide and a legacy sports-stream catalogue, but these parts do not share one match model or one consistent match journey. A match opens a “Where to watch” panel rather than a match centre. Scores are also fetched directly by the app while the native server already has a separate scores route. The result is difficult to personalize, audit and extend across TV, tablet, phone and PC.

## Product concept

Sport becomes a calm, personal companion to live sport. It answers three questions in order: **What matters to me? Is it on my channels? What is happening in the match?** The page is driven by the active profile and its own IPTV guide, while public score data is labelled with its source and freshness.

The home page starts with one featured event chosen from the viewer's followed competitions and teams. It then offers focused rows: live now, next for my teams, on my channels, followed competitions, and recent results. A viewer can switch sport or competition without leaving the page. Empty states explain how to follow a competition or connect a TV guide; the page remains useful without a sports API key or IPTV subscription.

Opening an event leads to a Match Center with three deliberate states:

- **Before:** kickoff, participants, competition, venue and verified broadcast options; no score or result is exposed.
- **Live:** score, clock and timeline first, then line-ups, match statistics and the viewer's matching channels.
- **After:** final score, timeline, statistics, table/form context and permitted official video embeds when available.

Anti-spoiler is a first-class profile preference. It hides scores and outcome-bearing text in rows, notifications and player overlays until the viewer chooses to reveal them. A neutral reminder may say only that a followed team starts soon.

While a viewer watches one of their own live channels, an optional compact score/clock overlay can follow a selected match. It is hidden by default, has a clear reveal/hide action, and supports a manual timing offset for delayed IPTV. The offset is an explicit viewer adjustment; Sokoul does not infer or alter the stream's playback position.

## Scope

- Complete the Match Center and verify it on TV and PC in pre-match, live and finished states.
- Use one provenance-aware event model across scoreboards, Match Center, EPG matching and player overlay.
- Add selectable competitions, including the requested French competitions and F1 where an approved provider supplies them.
- Move provider-keyed requests behind authenticated Sokoul server routes with bounded shared caching and provider kill switches. Keep secrets on the server.
- Treat the viewer's IPTV guide as the primary source for “Where to watch”; any general broadcaster information is explicitly labelled as a hint.
- Add opt-in profile favourites, neutral reminders, and event/team/player detail surfaces where permitted data exists.
- Add ScoreBat or another provider only when the server has a configured token, the applicable terms allow this use, and the response supplies its own playable embed. No media extraction or player circumvention.
- Verify touch, mouse/keyboard and D-pad interaction on the applicable form factors; perform route, key and embedded-player reviews.

## Out of scope

- Buying or upgrading any API plan, creating a provider account, or using a paid key without a separate owner decision.
- Extracting streams, bypassing provider restrictions, inventing undocumented APIs, or scraping sites that refuse automated access.
- Automatically seeking, time-shifting or changing the IPTV stream to compensate for an overlay offset.
- Showing speculative broadcaster data as a confirmed channel listing.

## Success criteria

- One normalized event model with explicit provider/source, source event ID, retrieval time and data freshness.
- The app requests Sokoul first for supported data; configured provider secrets never reach app payloads, URLs, logs or client storage.
- Match Center content changes correctly across pre-match, live and post-match states and obeys anti-spoiler in every surface.
- IPTV matches are linked only when team names and time windows meet documented matching confidence; uncertain matches are labelled or omitted.
- All intended screens are rendered or checked on real devices, and test results and remaining device gaps are recorded without claiming unrun checks.

## Dependencies and constraints

- football-data.org free tier is a candidate for delayed football scores and fixtures; its required attribution must be visible and its limits respected.
- TheSportsDB TV schedules are not assumed available on its free tier; the documented schedule endpoint has a much lower free limit than premium.
- ESPN's current public scoreboard use and any new ESPN competitions need a rights/source review before expanding usage.
- The legacy sports-stream API remains a separate unverified provider until its use is explicitly disabled or replaced.
