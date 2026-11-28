## ADDED Requirements

### Requirement: Getting started

The web client SHALL show a newcomer which keys are essential, recommended and optional, their state, and the guide
for each.

#### Scenario: New member
- **WHEN** a member joins
- **THEN** they land on Getting started, which shows TMDB as essential and missing, with its guide

### Requirement: Key loans that the lender can always take back

A user SHALL be able to lend one of their own keys to another account and take it back at any time. Nothing SHALL be
lent by default, and members SHALL lend only when the owner allows it.

#### Scenario: Take back
- **WHEN** the lender takes back a loan
- **THEN** the borrower's next request no longer uses the lender's key

#### Scenario: Own key first
- **WHEN** the borrower saves their own key for that service
- **THEN** their own key is used, not the lent one
