## ADDED Requirements

### Requirement: Controls follow the view
The TV page SHALL show the group, the Direct | Guide choice and search in every view, the time jumps only in the Guide view, and the rarely used actions behind one "More" button.

#### Scenario: Upright tablet
- **WHEN** the TV page opens on a tablet held upright
- **THEN** no control lies outside the screen and groups are chips that scroll sideways

### Requirement: Readable channel rows
A channel row SHALL give the programme title its own line and put the channel, the time left and a progress line under it.

#### Scenario: Long programme title
- **WHEN** a programme title is up to 24 characters long
- **THEN** it shows whole on a tablet held upright
