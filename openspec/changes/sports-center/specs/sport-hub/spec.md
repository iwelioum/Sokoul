# sport-hub Specification

## ADDED Requirements

### Requirement: Profile-aware Sport home
The Sport home SHALL prioritize the active profile's selected teams and competitions while remaining usable when no favourites or IPTV guide are configured.

#### Scenario: Viewer has followed teams
- **WHEN** the Sport home is opened for a profile with followed teams
- **THEN** the home SHALL place eligible live and upcoming events for those teams before general competition rows
- **AND** SHALL not show score-bearing content when that profile's anti-spoiler policy hides it.

#### Scenario: Viewer has no favourites
- **WHEN** the Sport home is opened without followed teams or competitions
- **THEN** it SHALL show available live, upcoming and on-my-channels rows without requiring a setup flow.

### Requirement: Provenance-aware shared event model
Every sport surface SHALL use one normalized event representation that retains provider identity and retrieval freshness for the fields it displays.

#### Scenario: Event is assembled from more than one provider
- **WHEN** a score, lineup or broadcast claim comes from a different provider than the event schedule
- **THEN** the event representation SHALL retain provenance for each source contribution
- **AND** an ambiguous cross-provider match SHALL remain separate instead of being silently merged.

### Requirement: State-aware Match Center
The Match Center SHALL present pre-match, live, finished, postponed and unavailable states with only the fields supplied by an approved provider.

#### Scenario: Upcoming event under anti-spoiler
- **WHEN** the profile hides spoilers and the event has not started
- **THEN** the Match Center SHALL show pre-match information without a score, result-based form, or outcome-bearing highlight.

#### Scenario: Live event data becomes stale
- **WHEN** refresh fails and the cached event exceeds its provider freshness window
- **THEN** the Match Center SHALL mark the live status stale and SHALL not present its old clock as current.

### Requirement: Verified Where to watch
The Match Center SHALL prioritize channels from the viewer's own guide and distinguish confirmed guide matches from provider hints.

#### Scenario: Guide title and event match confidently
- **WHEN** team-name and kickoff-window checks pass the documented confidence rule
- **THEN** the channel SHALL be shown as a match in the viewer's guide.

#### Scenario: Match is uncertain
- **WHEN** the guide title or time window does not meet the confidence rule
- **THEN** the channel SHALL be omitted or explicitly labelled as a possible match.

### Requirement: Server-owned sports credentials
Provider-keyed sport requests SHALL be made through authenticated Sokoul server routes, with credentials held only by the server.

#### Scenario: Client requests a score feed
- **WHEN** an authenticated app requests supported sport data
- **THEN** Sokoul SHALL check its shared bounded cache before making an upstream request
- **AND** SHALL never return or log a provider secret.

#### Scenario: Provider is disabled or rate-limited
- **WHEN** the owner disables a provider or its quota is exhausted
- **THEN** the server SHALL stop calls to that provider and return a clear unavailable/stale state without an unapproved alternate route.

### Requirement: Spoiler-safe player overlay and reminders
Score overlays and kickoff reminders SHALL obey the same profile spoiler policy as the Sport home and Match Center.

#### Scenario: Overlay is enabled during live TV
- **WHEN** a viewer selects a match for the current live channel
- **THEN** the overlay SHALL show only policy-allowed match information
- **AND** a timing offset SHALL affect the overlay clock only, never stream playback position.

#### Scenario: Reminder fires under anti-spoiler
- **WHEN** a profile opted into kickoff reminders and anti-spoiler is enabled
- **THEN** the reminder SHALL use neutral wording without a score, result or outcome-bearing title.

### Requirement: Rights-respecting video embeds
Video summaries SHALL be shown only from an approved provider response through that provider's supplied player URL.

#### Scenario: No server token or eligible video
- **WHEN** the server lacks a provider token or no permitted video is returned
- **THEN** the app SHALL show no player and SHALL retain a clear empty state.

#### Scenario: Viewer selects an eligible embed
- **WHEN** the viewer opens a permitted summary
- **THEN** Sokoul SHALL validate the embed host and load the provider-supplied player without extracting a media URL.
