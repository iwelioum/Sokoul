# private-instance Specification

## Purpose
TBD - created by archiving change manage-members. Update Purpose after archive.

## Requirements

### Requirement: Invitations bound to an e-mail

An invitation SHALL carry the invitee's e-mail, and joining through Cloudflare SHALL require the verified Access
e-mail to match it.

#### Scenario: Forwarded code
- **WHEN** someone signed in to Access as another e-mail uses the code
- **THEN** the server answers `403 invite_email_mismatch` and the code stays valid

### Requirement: The owner manages members

The owner SHALL list members and pending invitations, revoke an invitation and remove a member with all their data.

#### Scenario: Remove a member
- **WHEN** the owner removes a member
- **THEN** that member's devices are signed out and their keys and progress are deleted

### Requirement: Account security for every user

A user SHALL change their passphrase after giving the current one, and SHALL sign out every other device.

#### Scenario: Lost phone
- **WHEN** a user chooses "sign out my other devices"
- **THEN** every session but the current one stops working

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
