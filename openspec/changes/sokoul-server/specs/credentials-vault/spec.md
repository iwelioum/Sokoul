## ADDED Requirements

### Requirement: Each user brings their own keys

Credentials SHALL belong to one user. The server SHALL never use one user's credentials for another user, and SHALL have no server-wide service keys.

#### Scenario: Second user without Real-Debrid
- **WHEN** an invited user without a Real-Debrid key plays a title
- **THEN** Real-Debrid sources are not offered to them, even though the owner has a key

### Requirement: Validate before storing, never show back

A credential SHALL be checked against the real service before it is saved. Stored secrets SHALL be encrypted at rest, and no route SHALL return them in clear; the apps SHALL show only a mask (`•••• 1234`) and the last check's verdict.

#### Scenario: Wrong IPTV password
- **WHEN** the user saves an Xtream account with a wrong password
- **THEN** nothing is stored, the fields keep what was typed, and the message says the provider refused the user name or password

### Requirement: A tutorial for every service

Every service on the "API et sources" page SHALL have a tutorial in plain French and English: what it adds to Sokoul, how to get the key in numbered steps, whether it costs money, and what Sokoul does with it.

#### Scenario: First-time user
- **WHEN** a user who does not know what TMDB is opens its card
- **THEN** the tutorial explains it in one sentence, then lists the steps to create the key, with a link and a QR to open them on a phone
