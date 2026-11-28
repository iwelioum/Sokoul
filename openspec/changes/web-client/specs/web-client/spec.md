## ADDED Requirements

### Requirement: Private web access on every device

The web client SHALL be reachable only through the Sokoul server's network lock and SHALL require a Sokoul session for everything but sign-in.

#### Scenario: iPhone away from home
- **WHEN** the owner opens the private address on his iPhone on mobile data
- **THEN** Cloudflare Access asks for his e-mail code, then Sokoul asks him to sign in, then his profiles appear

### Requirement: Plays what Safari cannot

A source Safari cannot play SHALL be remuxed to HLS by the server so it plays on the iPhone and in Safari on macOS.

#### Scenario: MKV with AC3
- **WHEN** the owner plays an MKV with AC3 audio in the web client on the iPhone
- **THEN** it plays with sound
