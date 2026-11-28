## ADDED Requirements

### Requirement: Hero
Home SHALL open on a full-bleed hero 820 dp tall (landscape) or 1100 dp (portrait) with left and bottom scrims, showing in order: studio line, title logo (or Titre héros), one metadata line (rating stars, year, duration, "Finit à hh:mm", audio language), ratings as outlined badges (IMDb, Rotten Tomatoes, Metacritic), up to three genres as Secondaire text, a two-line synopsis, the main button and up to four round buttons. Page dots SHALL sit centred under the hero.

#### Scenario: Auto-advance
- **WHEN** the hero is not focused for 8 s
- **THEN** the next title cross-fades in 300 ms and its title rises 24 dp

### Requirement: Rails
Rails SHALL follow the hero with a Titre de rangée and cards on the page margin: "Continuer à regarder" (vignettes with progress), "Top 10" (posters with rank figures in the bottom-left corner), recommendations ("Parce que vous avez regardé …") and genres.

#### Scenario: Moving down
- **WHEN** focus moves from the hero to the first rail
- **THEN** the hero dims to 40 % and scrolls so the rail title sits 160 dp below the bar
