## ADDED Requirements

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
