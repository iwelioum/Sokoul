## ADDED Requirements

### Requirement: Run Ktor sources independently of the legacy backend

The Sokoul server SHALL be runnable in a Linux container with its web client, persistent data and separate key storage. Its container configuration SHALL allow only loopback access and SHALL disable requests to the legacy sports upstream.

#### Scenario: Smoke test with the legacy stack stopped

- **WHEN** a fresh container starts without any legacy services
- **THEN** its health endpoint and web client respond, the Kotlin source registry remains available, and sports stream requests fail without contacting a legacy service

### Requirement: Use normal DNS for server catalogue requests

Ktor's catalogue adapters SHALL use the configured public-internet HTTP client's resolver and socket guard.

#### Scenario: A catalogue host cannot be reached through normal DNS

- **WHEN** a catalogue host does not resolve or cannot be reached through the guarded client
- **THEN** the server returns its normal source failure outcome without querying an alternate DNS service
