## ADDED Requirements

### Requirement: Account available with the PC off

A member's history, resume points, My List, profiles and settings SHALL be available to each of their signed-in
devices whether or not the owner's PC is on.

#### Scenario: PC off
- **WHEN** the owner's PC is off and a member signs in on a new device
- **THEN** the device shows the member's profiles, My List and resume points

### Requirement: Keys follow their owner only

A user's provider keys SHALL be stored sealed and SHALL be returned only to that user's own signed-in devices.

#### Scenario: New device
- **WHEN** a member links a new device
- **THEN** it receives that member's keys, and no other account can read them

#### Scenario: Revoked device
- **WHEN** a device is revoked
- **THEN** its next request for keys is refused

#### Scenario: Browser session
- **WHEN** a browser signed in through Access asks for the key values
- **THEN** it is refused (`device_only`) and sees only which services have a key and when they changed

### Requirement: Video never through the cloud

The account cloud SHALL NOT fetch, relay or unlock any video, nor call Real-Debrid or an IPTV provider.

#### Scenario: Playback
- **WHEN** a member plays a title away from home
- **THEN** the video goes from their provider to their device, and the cloud only receives the resume point
