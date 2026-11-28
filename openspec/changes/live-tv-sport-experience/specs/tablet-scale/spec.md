## ADDED Requirements

### Requirement: One scale for a tablet held upright
A tablet held upright SHALL draw every page at the upright density (1120 dp across).

#### Scenario: Page not adapted on its own
- **WHEN** the TV, Sport or a collection page opens on a tablet held upright
- **THEN** its text and controls have the same size as on the home rows

### Requirement: A tablet's navigation stays reachable by touch
On a tablet the navigation SHALL stay on screen; upright it SHALL be a bottom tab bar above the system gesture area.

> Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.

#### Scenario: Tabs upright
- **WHEN** the tablet is held upright on any section
- **THEN** every section tab shows its icon and label, none hidden under the gesture bar
