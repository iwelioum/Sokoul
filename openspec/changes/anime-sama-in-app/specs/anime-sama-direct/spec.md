## ADDED Requirements

### Requirement: Anime-Sama without the Sokoul server
When the Sokoul server cannot be reached, the app SHALL read Anime-Sama itself and offer the episode's players, labelled with the site's language, opened by the local extractor.

#### Scenario: Server off, VF available
- **WHEN** a viewer opens an anime episode whose Anime-Sama season declares `vf` and the Sokoul server refuses connections
- **THEN** the versions list SHALL include Anime-Sama VF players for that episode
- **AND** choosing one SHALL open it through the local extractor

#### Scenario: Server on
- **WHEN** the Sokoul server answers the Anime-Sama lookup
- **THEN** the app SHALL use the server's answer and make no direct request to the site

#### Scenario: Numbered French edition on an older season
- **WHEN** a season declares or links directly to a numbered French edition and serves its players in an external `episodes.js` file
- **THEN** the requested episode's French players SHALL be found even when its VOSTFR edition has fewer episodes
- **AND** a placeholder embed with no video identifier SHALL NOT advertise a French version

### Requirement: Secure lookup for the catalogue host only
The app SHALL resolve Anime-Sama hosts through DNS over HTTPS and SHALL refuse private, loopback or link-local answers; other hosts SHALL keep the system resolver.

#### Scenario: Blocked system DNS
- **WHEN** the system resolver answers a blocking address for `anime-sama.to`
- **THEN** the app SHALL use the public address given by DNS over HTTPS

### Requirement: Tokenised player references
The app SHALL resolve `lien:<id>` references with the season page's token and session cookie, retrying once with a fresh page when the token has expired, and SHALL drop references that do not resolve to a player URL.

#### Scenario: Expired token
- **WHEN** the first resolution answers `{"erreur":"expire"}`
- **THEN** the app SHALL fetch the season page again and retry once with the new token
