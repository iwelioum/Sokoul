## ADDED Requirements

### Requirement: Nobody outside reaches the instance

The server SHALL listen on localhost (and the LAN only when the owner enables it). Remote access SHALL go through Cloudflare Tunnel with Cloudflare Access, and the server SHALL reject a remote request whose Access assertion is missing, expired or signed by another team.

#### Scenario: Stranger with the address
- **WHEN** someone who is not on the Access allowlist opens the instance's address
- **THEN** Cloudflare Access asks for an allowed e-mail and the request never reaches Sokoul

#### Scenario: Forged header
- **WHEN** a request carries a `Cf-Access-Jwt-Assertion` not signed by the team's keys
- **THEN** the server answers 403 and logs the attempt without the token

### Requirement: Every call needs a session

Every route except health and the device-link page SHALL require a Sokoul session. Sessions SHALL expire after 30 days without use and SHALL be revocable per device.

#### Scenario: Revoked TV
- **WHEN** the owner revokes "Salon TV" from the device list
- **THEN** the TV's next call is refused and the TV shows the sign-in code screen

### Requirement: Devices link without a keyboard

A TV SHALL sign in by showing a short code and a QR; a signed-in phone or computer SHALL confirm it. A code SHALL expire after 10 minutes and work once.

#### Scenario: Link from the phone
- **WHEN** the owner scans the TV's QR with a signed-in phone and confirms
- **THEN** the TV is signed in within 5 seconds and lands on profile choice
