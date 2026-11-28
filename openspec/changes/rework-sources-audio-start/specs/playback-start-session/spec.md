## Purpose

Turn a play request into exactly one active version, keep that version once it plays, and report failures and manual choices without silently replacing what the viewer watches.

## ADDED Requirements

### Requirement: One active attempt per play request

Each play request SHALL have one active attempt at a time. A response, link or player callback that belongs to a superseded attempt or request SHALL NOT open, replace or reconfigure the player.

#### Scenario: Two Play presses then another episode
- **WHEN** the viewer presses Play twice and then opens another episode
- **THEN** only the latest episode is opened, once, and callbacks of the earlier attempts change nothing

#### Scenario: Late versions arrive after the start
- **WHEN** a version is playing and search services answer with more versions, including another route to the same file
- **THEN** the new versions appear in the versions panel and the playing version, its position and its audio track do not change

### Requirement: An active version is not replaced by ranking or language checks

Once a version is active, Sokoul SHALL NOT stop it to open another version because of the ranking, a newly found version or a missing preferred language. A missing preferred language detected after activation SHALL be recorded as an observation of that file and SHALL be reported in the player with an action to listen in an available language and an action to see the versions. A better version MAY be offered, and SHALL only open when the viewer accepts.

#### Scenario: Preferred language missing after the start
- **WHEN** Italian is preferred and the active version exposes only English and Spanish tracks
- **THEN** playback continues, the player offers "No Italian audio · Playing in English" and "See versions", and no other version opens

#### Scenario: Language check while preparing
- **WHEN** French is preferred, the version being prepared exposes only English tracks before any audio output, and another plausible version declaring French is available within the start budget
- **THEN** Sokoul may prepare that other version instead, and a single fallback decision is shown if none has a preferred language when the budget ends

### Requirement: Ask before releasing unavailable-language audio

When the fallback is Ask and the named tracks prove that no wanted language is present after pre-activation alternatives have been considered, Sokoul SHALL keep the picture playing with sound held and display the language notice. "Keep Watching" SHALL release sound and clear the notice without reopening the file. "See Versions" SHALL retain its existing action. EngineDefault SHALL retain its existing audible activation behaviour.

#### Scenario: Confirm an available track when preferred audio is missing
- **WHEN** French is the only wanted language, fallback is Ask, the file has English audio only and no other version can be tried before activation
- **THEN** the picture plays with sound held and the language notice is visible
- **AND** accepting "Keep Watching" releases sound without reopening or repeating the notice

#### Scenario: Engine default fallback stays audible
- **WHEN** the same file opens with fallback EngineDefault
- **THEN** sound is released at activation and the existing language notice does not interrupt playback

### Requirement: Select built-in source search services

Playback settings SHALL let the viewer enable Torrentio and Comet individually using the existing search service preference. Both SHALL be enabled when the preference is absent. The settings SHALL keep at least one service enabled and display its actual saved state.

#### Scenario: Disable one service and retain the last service
- **WHEN** the viewer disables Comet and then tries to disable Torrentio
- **THEN** only Torrentio remains enabled and its row still shows On
- **AND** fresh source searches use the same saved service selection

### Requirement: A version picked by hand reports its own failure

When the viewer picks a version and it fails, Sokoul SHALL show that version's error and offer to retry it or to choose another version, instead of starting another version automatically.

#### Scenario: Picked version fails while another answers
- **WHEN** the viewer picks a version that fails and another version is available
- **THEN** the failure of the picked version is shown, and the other version opens only if the viewer chooses it
