## ADDED Requirements

### Requirement: The owner decides who may use each unverified source

Each streaming site and the sports streams SHALL have an access level (`off`, `owner`, `all`). The default SHALL be
`owner`, and the server SHALL neither query nor start a source the caller may not use.

#### Scenario: A member looks for versions
- **WHEN** a member asks for the versions of a film while the sites are at their default
- **THEN** no site is queried for them, and only their own Real-Debrid results are listed

#### Scenario: The owner opens a site to everyone
- **WHEN** the owner sets Coflix to `all`
- **THEN** the member's next version search includes Coflix

### Requirement: Attribution

The web client SHALL show a Credits page with TMDB's notice.

#### Scenario: Credits
- **WHEN** a user opens Account › Credits
- **THEN** the page says the product uses the TMDB API but is not endorsed or certified by TMDB
