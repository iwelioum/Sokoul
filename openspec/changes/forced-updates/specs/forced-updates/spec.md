## ADDED Requirements

### Requirement: Devices get updates where they are linked
The account cloud SHALL serve the signed manifest and file to a session.

#### Scenario: TV linked to the cloud
- GIVEN a published 1.1.1 and a TV on 1.1.0 linked to account.sokoul.example
- WHEN the TV checks
- THEN it receives the signed manifest, and `/file` streams the APK

### Requirement: A required version blocks the app
When a verified manifest's `minVersionCode` is above the installed code, the app SHALL show only the update screen
and start the download.

#### Scenario: Back pressed on the update screen
- THEN the screen stays

#### Scenario: Optional release
- GIVEN `minVersionCode` 0
- THEN only the Settings row offers it
