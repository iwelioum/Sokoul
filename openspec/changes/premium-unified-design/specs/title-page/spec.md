## ADDED Requirements

### Requirement: Ambient title page
The title page SHALL show the artwork full-bleed and blurred (radius 80, 55 % black) behind a rounded hero card (radius 40) holding back, studio line, title logo, metadata, ratings, synopsis, main button ("Lecture" or "Reprendre · S1, É3") and round buttons (Ma liste, Rappel, Épisodes, Plus).

#### Scenario: Resuming
- **WHEN** a series has an episode in progress
- **THEN** the main button reads "Reprendre · S1, É3" with the remaining time under it

### Requirement: Versions, episodes, people, information
Below the card the page SHALL list, on the page margin: Versions (capsules "4K HDR · MULTI", "1080p · VF" …, the best one focused by default), seasons as a segmented control and episode vignettes, cast as 160 dp portraits with names, and an Information block in three columns (Informations, Langues, Versions).

#### Scenario: Choosing a version
- **WHEN** the viewer selects "1080p · VF"
- **THEN** that capsule fills white and the main button plays that version
