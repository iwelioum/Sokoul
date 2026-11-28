## Purpose

Judge a version's audio and select the audio track the same way everywhere, for any language the viewer prefers: in the ranking, the source preferences, the mid-play upgrade offer, the session's language checks and the PC and TV players.

## ADDED Requirements

### Requirement: Audio preference in any language

The viewer's audio preference SHALL be an ordered list of languages, any ISO 639-1 language or "original audio", with a behaviour when none is available and a separate subtitle choice. It SHALL only order versions and tracks: every version and track SHALL stay listed and selectable whatever the preference, the system language or the interface language.

#### Scenario: Italian preferred on a French system
- **WHEN** the preference is "Italian, then original audio" and the interface is in French
- **THEN** versions declaring Italian rank first, a file's Italian track is selected, and French versions and tracks remain listed and selectable

### Requirement: Optional wanted-language source filter

The versions panel SHALL offer an optional "Your languages" filter using the shared audio evaluation, the viewer's ordered languages, remembered track languages and the work's original language. It SHALL intersect other active filters and be cleared by resetting filters or starting a new search revision. It SHALL be off by default.

#### Scenario: Filter versions by the viewer's languages
- **WHEN** the viewer enables "Your languages"
- **THEN** only versions matching the shared audio verdict remain within the other active filters, including MULTI versions with a wanted language
- **AND** disabling or resetting the filter restores the versions allowed by the remaining filters

### Requirement: Previous audio preferences migrated once

The previous preference SHALL be migrated once without loss: VF and MULTI to "French, then original", VO to "original", VOSTFR to "original" with French subtitles, System to "system language, then original".

#### Scenario: Previous VOSTFR preference
- **WHEN** a viewer who had chosen VOSTFR opens Sokoul after the update
- **THEN** the preference reads "original audio" with French subtitles

### Requirement: Original audio is the work's language

"Original audio" SHALL mean the work's original language from the catalog. A file's own "Original" or "VO" label SHALL only be used when the work's language is unknown. A version that declares languages without the work's language SHALL NOT count as the original.

#### Scenario: Dub listed before the original
- **WHEN** the original is wanted for an English-language film and a file's tracks are French, Spanish, English
- **THEN** the English track is selected

#### Scenario: Italian work with Italian and English audio
- **WHEN** the original is wanted for an Italian film and a release declares ITA and ENG
- **THEN** the release counts as containing the original and is not ranked as a foreign dub

#### Scenario: "Original" label contradicts the work's language
- **WHEN** the original is wanted for a Japanese work and the file has a Japanese track and an English track labelled "Original"
- **THEN** the Japanese track is selected

### Requirement: One audio evaluation for every decision

Sokoul SHALL evaluate how a version's audio matches the preference with a single evaluation that takes into account the languages declared by the version, what its label implies, the languages observed during a past viewing and the work's language. The ranking, the source and hoster preferences, the mid-play upgrade offer and the session's language checks SHALL use this evaluation.

#### Scenario: A foreign dub remembered as the original
- **WHEN** the original is wanted for an English film, a release declares Spanish only, and a past viewing recorded it as VO
- **THEN** the ranking, the source preferences and the upgrade offer do not treat it as the original

#### Scenario: Source preferences cannot lift a dub above the original
- **WHEN** the original is wanted and two web versions differ only by their site, one a foreign dub and one a plain release
- **THEN** the site priority does not place the dub before the plain release

### Requirement: Wanted audio track selected before the viewer hears another

When a version opens, the player SHALL select its audio track by this order: a track the viewer chose in this session, then each preferred language in order (main tracks before commentary or audio description), then the configured fallback. The PC and the TV SHALL apply the same rule. The player SHALL set the track before the first audio output when the engine allows it, within a bounded wait.

#### Scenario: French preferred in a file whose default track is English
- **WHEN** French is preferred and the file exposes English (default), French and Italian main tracks
- **THEN** the first audible track is French and the other tracks remain selectable

#### Scenario: Viewer picks a track
- **WHEN** the viewer selects Italiano in the audio menu during playback
- **THEN** the player switches to that track at the same position and keeps it for the rest of this playback
