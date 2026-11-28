# control-centre Specification

## Purpose
TBD - created by archiving change control-centre. Update Purpose after archive.

## Requirements

### Requirement: Owner-only control centre

The server SHALL answer `/api/admin/*` to the owner only; a member SHALL get 403. The web page `#/admin` SHALL be
reachable from the owner's settings only.

#### Scenario: Member asks
- **WHEN** a member calls `GET /api/admin/overview`
- **THEN** the server answers 403 `owner_only`

### Requirement: Emergency cut of remote access

While remote access is cut, every request arriving through Cloudflare that passes the Access lock SHALL get 503
`remote_off`, and requests from home SHALL work. Streams already running are not cut; "revoke every device" stops
them. The cut SHALL NOT be lifted through Cloudflare.

#### Scenario: Cut, then lifted from home
- **WHEN** the owner cuts remote access and a request then arrives with a Cloudflare header
- **THEN** it gets 503 `remote_off`, and only a request from home can turn remote access back on

### Requirement: Revoke every device

"Déconnecter tous les appareils" SHALL revoke every active session except the caller's.

#### Scenario: Two members' devices
- **WHEN** the owner revokes all while a member and a second owner device are signed in
- **THEN** both are signed out and the owner's current session still works

### Requirement: Admin log without personal data

Each owner action on the instance SHALL be logged with its time and an id. The log SHALL NOT hold e-mails, keys or
viewing history.

#### Scenario: Invite logged
- **WHEN** the owner invites `sam@example.com`
- **THEN** the log has `invite_created` with the invite id, and the e-mail is not in the log

### Requirement: Alerts

The overview SHALL raise `domain_soon` when the renewal date is 30 days away or less, and `domain_expired` once it
has passed.

#### Scenario: Renewal close
- **WHEN** the renewal date is 20 days away
- **THEN** the overview lists `domain_soon` with `days: 20`
