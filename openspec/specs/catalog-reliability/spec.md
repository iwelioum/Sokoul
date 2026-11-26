# catalog-reliability Specification

## Purpose
TBD - created by archiving change catalog-reliability. Update Purpose after archive.

## Requirements

### Requirement: Cached catalogue navigation survives imports

The application SHALL keep committed channel and programme reads available while an import holds the writer, and protect the populated channel catalogue from incomplete refreshes.

#### Scenario: A provider refresh ends mid-stream

- **WHEN** an Xtream channel refresh fails after streaming part of a new catalogue
- **THEN** the previously populated channel catalogue remains available

### Requirement: Video and audio attributes retain their meaning

The version list SHALL expose available 4K candidates across language preferences and distinguish declared French audio from French subtitles.

#### Scenario: A film has a 4K candidate without French audio

- **WHEN** French is preferred and a separate 4K version is available in another language
- **THEN** the 4K view makes that version discoverable without changing automatic playback preference

#### Scenario: VF has more episodes than VOSTFR

- **WHEN** a catalogue season provides independently numbered VF and VOSTFR editions
- **THEN** the additional VF episodes remain discoverable and are not inferred from subtitle labels

### Requirement: Series discovery preserves episode identity

The application SHALL search series independently of the mixed results when Series is selected and keep playable episodes associated with the selected season.

#### Scenario: A shared title has both films and series

- **WHEN** the viewer chooses the Series tab for an ambiguous title
- **THEN** relevant series remain discoverable even when films dominate the mixed results
