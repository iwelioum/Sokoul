## ADDED Requirements

### Requirement: Framed KissKH versions

The server SHALL offer a KissKH episode found in KissKH's catalogue as a framed version whose address is the
developer's player for that episode, and SHALL NOT fetch that page itself.

#### Scenario: Episode found
- **WHEN** a member allowed to use KissKH asks for the versions of an episode KissKH has
- **THEN** a version labelled `KissKH · 2ivdeo.buzz` is listed after the other versions, and starting it returns
  `type: "frame"` with `https://2ivdeo.buzz/kisskh/<episode id>`

#### Scenario: Site refuses
- **WHEN** KissKH's catalogue answers 403
- **THEN** no further title is searched and the source is reported unavailable (`blocked`)

### Requirement: Framed player in the web client

The web client SHALL show a framed version in a sandboxed iframe from the allowed origin only, and SHALL use the
player's events for the resume point, the next episode and the fallback.

#### Scenario: Progress
- **WHEN** the framed player sends its position
- **THEN** the resume point of the episode is saved at most every 15 s and when leaving the player

#### Scenario: Another origin
- **WHEN** a framed version's address or a message comes from another origin
- **THEN** it is not framed, or the message is ignored

### Requirement: Apps leave framed versions out

The PC and Android apps SHALL NOT offer a framed version.

#### Scenario: KissKH returns a player page
- **WHEN** a web source returns a `LinkFormat.Frame` link to the PC or Android app
- **THEN** the versions list leaves it out and keeps the direct media links
