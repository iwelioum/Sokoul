## ADDED Requirements

### Requirement: One navigation bar
Every landscape screen except the player and the full guide SHALL use the glass navigation pill with the avatar on the left, the seven sections (Accueil, Ma liste, Films, Séries, Animés, Collections, TV) and search on the right. The current section SHALL show a white 18 % fill; the focused tab SHALL fill white with ink.

#### Scenario: Opening Films
- **WHEN** the viewer selects Films
- **THEN** the Films tab shows the active fill and the page below cross-fades in 300 ms

### Requirement: Bottom bar in portrait
On a tablet or phone held upright the sections SHALL move to a bottom glass bar (icon 30, label 20); the avatar and search stay at the top corners.

#### Scenario: Rotating the tablet
- **WHEN** the tablet turns from landscape to portrait on Home
- **THEN** the pill disappears, the bottom bar appears with Accueil active, and content keeps the same physical size
