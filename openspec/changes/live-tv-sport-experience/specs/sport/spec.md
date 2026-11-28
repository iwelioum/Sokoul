## ADDED Requirements

### Requirement: Where to watch from the owner's guide
For a match, the page SHALL list first the owner's channels whose guide holds a programme naming both clubs during the match window.

#### Scenario: Match in the guide
- **WHEN** the guide has "Marseille / Le Mans" on a channel at the match time
- **THEN** that channel is listed first in Where to watch, with its programme

#### Scenario: Match not in the guide
- **WHEN** no programme names both clubs
- **THEN** the page says so and shows the league's usual French broadcaster as a hint only

### Requirement: Match page
Opening a match SHALL show its key events, line-ups, team stats, league table and last results when the data source has them.

#### Scenario: Finished match
- **WHEN** a finished Ligue 1 match is opened
- **THEN** its goals with minute and scorer, both line-ups and the Ligue 1 table are shown
