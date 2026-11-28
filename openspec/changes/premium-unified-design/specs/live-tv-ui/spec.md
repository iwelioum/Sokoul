## ADDED Requirements

### Requirement: Guide
The guide SHALL show the focused programme on top (channel logo on a neutral plate, number and name, LIVE label, title 56, time range with progress and remaining time, synopsis, picture-in-picture preview 560 × 315 on the right), then filters (group, Maintenant, Ce soir, Demain, Rechercher), a time scale, and channel rows 96 dp tall with programme blocks on `surface/plaque`. The current time SHALL be a red line with a red time label.

#### Scenario: Moving along a row
- **WHEN** the viewer moves right onto the next programme
- **THEN** the block fills white with ink and the header cross-fades to that programme in 140 ms

### Requirement: Sport
The sport view SHALL open on a hero still of the featured match with LIVE, minute, the teams and score in Titre héros, then "En direct maintenant" (vignettes with the match still and the score as overlay) and "Toutes les chaînes" (channel logos on neutral plates).

#### Scenario: No live match
- **WHEN** nothing is live
- **THEN** the hero shows the next match with its start time and a "Rappel" round button
