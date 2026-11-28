## ADDED Requirements

### Requirement: Web catalogue with the PC off

The web client SHALL let a signed-in member browse the home, films and series pages, search, and open titles,
seasons and people while the owner's PC is off.

#### Scenario: PC off
- **WHEN** the PC is off and a member opens `account.sokoul.example`
- **THEN** the home page shows its rows, with the member's Continue watching, and a title opens with its details

### Requirement: Same rows as the apps

The web pages SHALL use the page plans of the apps, exported from the Kotlin code, never a hand-written copy.

#### Scenario: Plan changed in Kotlin
- **WHEN** a row is added to `PagePlans` and `plans.json` is not regenerated
- **THEN** a test fails

### Requirement: No playback through the cloud

The account cloud SHALL NOT fetch, relay or unlock video. In cloud mode the web client SHALL say where to watch
instead of offering Play.

#### Scenario: Play in cloud mode
- **WHEN** a member opens a film in the web client served by the cloud
- **THEN** no Play button calls the cloud; the page says to watch on the TV or tablet app, or on the PC when on

### Requirement: Optional anime and manga catalogue
The Worker SHALL serve the web client's anime catalogue, genres, manga catalogue, work details, chapters, manga page
URLs and airing calendar from AniList and MangaDex without relaying media bytes.

#### Scenario: Optional provider unavailable
- **WHEN** AniList or MangaDex is unavailable or returns an invalid response
- **THEN** the affected catalogue request returns its stable provider error and other site sections remain usable

#### Scenario: Manga chapter reading
- **WHEN** a signed-in member opens a chapter
- **THEN** the Worker returns only validated HTTPS page URLs from approved MangaDex image hosts and the browser fetches
  the images directly from MangaDex

### Requirement: Curated collections and calendars
The Worker SHALL serve the exported anime page plan, curated saga list and details, AniList airing schedule, and TMDB
release calendar while keeping member-specific progress private.

#### Scenario: Exported anime plan
- **WHEN** the app's anime page plan changes in Kotlin
- **THEN** regeneration of `plans.json` updates the cloud plan and the existing plan freshness test detects stale data
