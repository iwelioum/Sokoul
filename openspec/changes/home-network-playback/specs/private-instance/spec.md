## ADDED Requirements

### Requirement: Declared home network

With `lan=true` and `lan.subnets` set, the server SHALL let through without Cloudflare Access only callers inside the
declared blocks, plus loopback.

#### Scenario: Neighbour network
- **WHEN** `lan.subnets=192.168.0.0/24` and a caller comes from 192.168.1.42
- **THEN** the network lock refuses it

### Requirement: Where video plays at home

When video is refused through the tunnel and the server listens on the home network, the refusal SHALL name the
address to open at home.

#### Scenario: Phone away from home
- **WHEN** a phone starts a video through sokoul.example
- **THEN** it gets `remote_video_off` with `homeUrl` http://192.168.0.x:25570
