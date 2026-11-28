# resilience Specification

## Purpose
TBD - created by archiving change resilience. Update Purpose after archive.

## Requirements

### Requirement: Optional blocks fail quietly

The web client's home, films, series and anime pages SHALL remove a row whose service fails, SHALL show a
single message with Retry when no titles row of the page could load, and SHALL never be left blank.

#### Scenario: One row fails
- **WHEN** one row of the home page answers 502 and the others load
- **THEN** that row is not shown and no error text appears on the page

#### Scenario: Every row fails
- **WHEN** every row of a page fails
- **THEN** the page shows one message with a Retry button

### Requirement: Health tells the truth

`/health` SHALL check the database and SHALL answer 503 with `status: degraded` when it does not answer. The
owner SHALL see each part's state at `GET /api/health`, and a member SHALL get 403.

#### Scenario: Database gone
- **WHEN** the database cannot answer
- **THEN** `/health` answers 503 `{"status":"degraded",...}`

### Requirement: Version handshake

Every API answer of the PC server and of the account cloud SHALL carry `Sokoul-Api` (static files are
exempt). On the PC server the check runs after the network lock, so refusals stay logged. A request whose `Sokoul-Api` is lower than the minimum SHALL get
426 `client_too_old`. A request without the header SHALL be served.

#### Scenario: Old client
- **WHEN** a request sends `Sokoul-Api: 0`
- **THEN** the server answers 426 `{"error":"client_too_old"}`
