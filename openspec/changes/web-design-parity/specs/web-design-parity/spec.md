## ADDED Requirements

### Requirement: The web client looks like the apps

Every web screen SHALL reproduce the structure, proportions and states of the same screen in the PC/TV apps, with the same tokens and type scale.

#### Scenario: Home side by side
- **WHEN** the home of the PC app and of the web client are shown at the same width with the same data
- **THEN** the hero, the navigation, the row headings and the cards line up and read the same

### Requirement: One title per row

Every row SHALL have exactly one heading, a word or a short phrase, with no kicker above it and no line under it.

#### Scenario: Top 10
- **WHEN** the home page shows the week's top films
- **THEN** the row reads "Top 10 films" and nothing else above or below the heading
