## ADDED Requirements

### Requirement: Encrypted daily backup
The server SHALL write, at least once a day, one backup holding the database and the vault key, sealed with
AES-256-GCM under a backup key distinct from the vault key, and SHALL keep the 14 newest.

#### Scenario: Tampered backup
- **WHEN** one byte of a backup file is changed
- **THEN** restore refuses it and the current database is untouched

### Requirement: Restore
`server restore` SHALL refuse while the server runs, SHALL check the database's integrity before using it, and SHALL
keep the replaced database aside.

#### Scenario: Round trip
- **WHEN** a backup is restored into a fresh data folder
- **THEN** the accounts and the vault's stored keys read back as before

### Requirement: Signed updates
A device SHALL install an update only when the manifest's signature verifies against the key built into the app, the
file's SHA-256 matches, its version code is higher, and its signing certificate equals the installed app's.

#### Scenario: Wrong signature
- **WHEN** the manifest is changed after signing
- **THEN** the app offers no update

### Requirement: Client versions
The control centre SHALL list the app versions in use with a device count, from the `Sokoul-Client` header.

#### Scenario: Two devices
- **WHEN** a TV on 1.1.0 and a tablet on 1.0.0 have used the server
- **THEN** the overview lists both versions, one device each
