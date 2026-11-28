## ADDED Requirements

### Requirement: Monochrome chrome
Interface chrome SHALL use only the neutral tokens of DESIGN.md. Colour SHALL come only from artwork and from the live state (`#FF3B30`). Icons SHALL be monochrome glyphs and SHALL NOT sit in coloured tiles.

#### Scenario: A settings category row
- **WHEN** the Playback category is shown in the settings list
- **THEN** its icon is a white glyph on the row with no coloured background

### Requirement: Type floors
On the 1920 frame, body text SHALL be at least 29 dp, secondary text at least 25 dp and titles at least 48 dp.

#### Scenario: Card metadata
- **WHEN** a continue-watching card shows "S1, É3 · reste 32 min"
- **THEN** the metadata is set in Secondaire 25

### Requirement: Focus as light
A focused element SHALL fill `#F5F5F7` with ink `#0B0B0C`, scale by its component's lift and cast the `ombre/levee` shadow, in 140 ms for rows and on a spring for cards and buttons.

#### Scenario: Focusing a poster
- **WHEN** a poster in a rail receives focus
- **THEN** it scales to 1.08, casts the shadow and a glint crosses it once

### Requirement: Loading and empty states
Every screen that loads content SHALL show skeletons shaped like the content while loading, and an empty or error state that names the cause and offers the recovery action.

#### Scenario: Home without a TMDB key
- **WHEN** Home opens and no catalogue source is configured
- **THEN** Home shows a full-bleed message "Ajoutez une source pour remplir l'accueil" with a "Configurer" button, not an empty page
