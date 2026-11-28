## ADDED Requirements

### Requirement: One account across devices

Profiles, resume points, history, My List and title alerts SHALL sync between every device signed in to the same account. Each item SHALL merge by its latest change, and a device SHALL keep working offline and sync when back.

#### Scenario: Resume on another device
- **WHEN** the owner stops an episode at 23:40 on the TV and opens Sokoul on the iMac
- **THEN** the iMac offers to resume that episode at 23:40

### Requirement: Nothing local is lost

On a device's first sign-in, its local data SHALL be uploaded and merged into the account.

#### Scenario: Tablet with history
- **WHEN** the tablet, which has 200 history entries, signs in for the first time
- **THEN** the account holds those entries and the other devices show them
