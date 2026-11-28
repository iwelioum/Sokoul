## ADDED Requirements

### Requirement: tvOS settings layout
In landscape, settings SHALL show the current category's glyph at 160 dp and its title (48) centred in the left half, and its rows in the right half. In portrait, settings SHALL open on the profile header (avatar 200, name, "Changer de profil") followed by the category rows (glyph 34, title, value, chevron) that push their page.

#### Scenario: Opening Lecture in portrait
- **WHEN** the viewer taps Lecture
- **THEN** the Lecture page slides in from the right with a "Réglages" back control and its rows

### Requirement: Text values instead of switches
On/off settings SHALL show "Activé" or "Désactivé" as their value and toggle on press; choices SHALL show the current value and open a glass list.

#### Scenario: Toggling next episode
- **WHEN** the viewer presses "Épisode suivant automatique"
- **THEN** its value changes from "Activé" to "Désactivé" without leaving the row
