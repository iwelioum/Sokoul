## ADDED Requirements

### Requirement: Transport
The player controls SHALL show, bottom-left on the page margin: episode line, title (48), technical badges and the audio line, the progress bar (4 dp, buffered 45 %, played white) with elapsed time and "−mm:ss · fin à hh:mm", then transport glyphs (40) left and tools right (Plus, Épisodes, Sous-titres, Audio, Versions, Watch party, Plein écran). Controls SHALL hide after 3 s without input.

#### Scenario: Pausing
- **WHEN** the viewer pauses
- **THEN** the controls stay visible and the title block shows the pause glyph state

### Requirement: Glass panels
Audio, subtitles, episodes, versions and options SHALL open as glass panels from the right edge (220 ms), 760 dp wide, title 48, rows as Ligne de liste with a check on the current choice. The versions panel SHALL list each version with badges, language and size, its service in Secondaire, and SHALL NOT show raw file names.

#### Scenario: Switching audio
- **WHEN** the viewer opens Audio and selects "Anglais 5.1"
- **THEN** the row fills white, the check moves to it and the panel closes after 400 ms
