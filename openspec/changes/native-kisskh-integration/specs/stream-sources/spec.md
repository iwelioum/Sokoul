## ADDED Requirements

### Requirement: Resolve KissKH playback in the native server

The native Sokoul server SHALL search and resolve KissKH titles and episodes through direct HTTPS requests to the provider's first-party interface. It SHALL use the guarded public-internet client, bounded responses, and an approved provider bundle hash. It SHALL NOT use proxy rotation, SOCKS egress, or browser impersonation.

#### Scenario: Provider interface matches an approved bundle

- **WHEN** a title and requested episode match KissKH metadata and the current provider bundle hash is approved
- **THEN** the server returns the validated HTTPS media URL as a KissKH source link

#### Scenario: Provider refuses or changes its interface

- **WHEN** KissKH refuses a direct request, returns a challenge, or its bundle hash is not approved
- **THEN** the source reports unavailable and does not try another network path

### Requirement: Do not present closed Streamed as a working source

The native server SHALL NOT claim Streamed event or playback availability while the provider's official site announces closure. It SHALL require an active authorized provider selection before replacing the sports source.

#### Scenario: Streamed remains closed

- **WHEN** the native sports catalog is requested without an active replacement
- **THEN** the server uses the existing ESPN metadata and user-configured IPTV paths and does not contact the legacy Streamed resolver
