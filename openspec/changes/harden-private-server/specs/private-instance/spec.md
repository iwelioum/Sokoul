## ADDED Requirements

### Requirement: No server call to a private address

Any request the server makes to an address chosen by a user or a third party SHALL be refused when the connection's
socket address is private, loopback, link-local, carrier-grade NAT or unspecified, including IP literals and
redirects.

#### Scenario: IPTV address on the home network
- **WHEN** a member saves an IPTV server `http://192.168.1.1:8080`
- **THEN** the server sends nothing to that address and the key is reported unreachable

### Requirement: No video through the tunnel unless the owner allows it

When `remote.video` is off, a request that came through Cloudflare to start a stream or read a stream's bytes SHALL
be refused with `403 remote_video_off`, and the web client SHALL explain that video plays at home.

#### Scenario: Play from a phone on mobile data
- **WHEN** a member opens a film on `sokoul.example` and presses Play
- **THEN** the page says video does not go through remote access, and the catalogue keeps working

### Requirement: Stream capabilities never logged

The call log SHALL write any `/api/stream/…` path as `/api/stream/***`.

#### Scenario: Log after playback
- **WHEN** the owner reads the server log after watching a film at home
- **THEN** no stream id appears in it
