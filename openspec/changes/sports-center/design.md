# Design: Sport as a personal live companion

## Experience principles

1. **Personal relevance before breadth.** The active profile's followed teams and competitions determine the hero and the first rows. The default remains useful without favourites.
2. **One event, one identity.** Screens consume the shared `SportEvent` model; adapters retain provider identities and provenance rather than silently converting records into `SportMatch`.
3. **The viewer's guide is the source of channel truth.** EPG matches are ranked by name and kickoff overlap. A confirmed channel is distinct from a generic broadcaster hint.
4. **The event state sets the content.** Pre-match, live and finished layouts are separate states, not one page with fields that happen to be null.
5. **Spoiler policy applies at the data boundary of presentation.** Every score-bearing surface (cards, hero, player overlay, reminder, recent-result row, notification) consults the same profile policy before rendering.
6. **Sport remains Sokoul.** Use the existing monochrome chrome, large type, generous margins, artwork and glass overlays. Team crests and provider artwork may retain their supplied colours; team colours do not become interface surfaces or focus colours. The D-pad, keyboard/mouse and touch all reach the same actions.

## Page structure

### Sport home

- A compact sport/competition selector and an optional profile-level filter.
- A featured event with status, participants, kickoff/clock/score as allowed by spoiler policy, and direct actions: Match Center, Where to watch, and (when applicable) show this match while watching.
- Short, ordered rows: Live now; Next for followed teams; On your channels; Followed competitions; Recent results. Rows with no eligible items disappear.
- A small source/freshness label on event details, not a raw provider code.
- “Manage favourites” and “Choose competitions” lead to existing settings patterns, not a new settings visual language.

### Match Center

- **Before:** a countdown only when its precision is trustworthy; lineups and broadcast data appear only when supplied. Scores, event timeline, result-based form and outcome-bearing highlights stay hidden under anti-spoiler.
- **Live:** live status, score, clock and verified key events; then lineups, team stats and current competition context. A clear stale-data state replaces an old live clock when refresh fails.
- **After:** final score, timeline, stats, table/form context and an optional official embedded player. Each video is loaded only when selected, and only from a provider-approved host.
- A stable action area offers “Where to watch” from the viewer's own IPTV guide, “Follow team/competition”, and “Show score on this channel” where a live channel is active.

### Player overlay

- Off by default and scoped to the current playback session; never stored in the playlist URL.
- Shows the selected match, score and clock only when spoiler policy allows it.
- Viewer chooses an offset in minutes for this event/session. The UI makes clear that it adjusts the overlay timing only; it does not seek the video.
- A single remote/mouse/touch action hides the panel. It does not intercept core play/pause/seek controls.

## Shared model and source merging

`SportEvent` carries a stable Sokoul ID, one or more provider IDs, sport, competition ID/name, start time, state, clock, participants, score, venue, event details, lineups, statistics, broadcast claims, provenance and `fetchedAt`/freshness. Every optional field remains nullable; absence is never converted to a false score or a zero statistic.

Provenance is field-aware: a score and a lineup may come from different approved providers. A source record carries provider ID, upstream event ID, retrieval time, freshness state and (when relevant) attribution text. Merge adapters match events only with explicit confidence checks; ambiguous matches remain separate. The UI does not present the source's usual broadcaster as a confirmed broadcast.

## Server and API shape

- Authenticated, session-protected `/api/sport/*` routes expose the normalized catalogue, event details and server-generated metadata. Personal favourites stay attached to the account/profile and do not affect shared provider cache keys.
- Provider credentials are read from server-only configuration/secret storage. They are never query parameters, response fields, test fixtures with real values, or log text.
- Cache keys include provider, competition/event and bounded date window. Responses have size/time limits; stale successful data may be served with an explicit stale marker. Per-provider rate limits, failure backoff and owner kill switches are required.
- The app tries Sokoul first. Direct fallback is allowed only for providers/endpoints approved for client access and represented by an explicit adapter; it must not bypass a server-side provider restriction.
- The legacy streaming-event catalog is not the source of canonical scores and must remain separately permission-gated until retired.

## Provider strategy and open decisions

- **football-data.org:** optional server adapter for its free coverage. Respect the documented 10 requests/minute free limit and show the required attribution. Its delayed scores cannot replace a live scoreboard.
- **ESPN:** existing scoreboard remains behind a provider adapter, but expansion to more competitions or summary data is blocked until its applicable terms and usage rights are recorded. Do not assume that a public endpoint is a licensed API.
- **TheSportsDB:** TV schedules are not part of the free default because the documented free schedule quota is restrictive. Implement only after the owner confirms a paid entitlement and cost, and only via server-side key storage.
- **ScoreBat:** do not put a token in the app. The server may cache the free feed when configured; it intentionally covers older events. Use the supplied embed URL as a player, never extract media. Validate the returned host and display empty/unavailable states.
- Additional provider adapters are accepted only with official docs, terms, quota, attribution, and data coverage written into the provider inventory before code.

## Persistence and privacy

- Favourites, chosen competitions and reminder preferences are profile-scoped and sync through the account server's existing profile-aware sync model.
- Match overlay selection and timing offset are local to the current session unless a later product decision explicitly asks for a persistent preference.
- No provider receives profile name, watch history or IPTV credentials. Requests contain only event/competition lookup identifiers needed by that provider.
- Reminders are opt-in per profile and use neutral wording under anti-spoiler. No score, opponent result or highlight title appears in notification text when anti-spoiler is active.

## Failure behaviour

- Empty schedules, stale results, provider refusal, rate limiting and unavailable embeds each have distinct states.
- A provider failure never triggers a proxy, browser impersonation, alternate hidden route or unbounded retry.
- EPG ambiguity is presented as “possible match” or omitted; it is never described as a confirmed broadcast.

## Verification approach

- Unit tests for provider parsing, provenance, event merge confidence, cache expiry/stale fallback, spoiler-safe text and reminder scheduling.
- Route tests for authentication, provider kill switches, rate limits, response-size/time bounds, and ensuring no key is returned or logged.
- Render Match Center in pre-match/live/finished states and Sport home with/without favourites, on phone, tablet, TV and PC form factors where render/device support exists.
- Live device review records device, orientation, input method and screenshot. No simulated fixture is described as live provider data.
