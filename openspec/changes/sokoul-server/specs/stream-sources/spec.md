## ADDED Requirements

### Requirement: Sokoul's own extraction

Web sources and embed hosts SHALL be resolved by Sokoul's own `sources` module, shared by the apps and the server. Each host SHALL have recorded-fixture tests, and a failure SHALL return a stable reason code, never a raw upstream message.

#### Scenario: Host changed its page
- **WHEN** a host's page no longer matches
- **THEN** the source reports `host_changed`, the next version is tried, and the player says the source is unavailable in plain words

### Requirement: One IPTV connection at a time

The server SHALL allow one stream per IPTV account at a time. A second device SHALL be told where it is playing and offered to take over.

#### Scenario: Second screen
- **WHEN** live TV plays on "Salon TV" and the owner starts a channel on the iPhone
- **THEN** the iPhone says "Already playing on Salon TV" and offers "Watch here instead"

### Requirement: Plays in Safari

A source that Safari cannot play (MKV, AC3, E-AC3, DTS) SHALL be remuxed to HLS by the server, copying the video, and the relay SHALL accept only URLs the server resolved itself, signed and expiring.

#### Scenario: MKV on the iPhone
- **WHEN** the owner plays an MKV with AC3 audio on the iPhone
- **THEN** it plays with sound in Safari
