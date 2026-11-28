# Updates and recovery: signed updates for the apps, encrypted backups and a restore

## Why

Phase 8 of the private-infrastructure plan. Today:
- a new APK reaches a device only by ADB from the PC;
- backups are a manual `server.ps1 backup`, unencrypted, next to the database, without the vault key;
- no command restores a backup;
- the control centre cannot say which app version each device runs.

## What changes

- **Encrypted daily backup, made by the server.**
  - Once a day, the server writes one file holding the database (`VACUUM INTO`) and the vault key, sealed with
    AES-256-GCM.
  - The seal uses a backup key that is not the vault key (`backup.key`, created on first use). The owner keeps a copy
    of the backup key apart, for example on a USB stick.
  - The server keeps the last 14 backups, and optionally writes a second copy to `backup.copyTo` (an external disk).
- **Restore.**
  - `server restore <file>` checks the seal and the database, keeps the current database aside, and puts the backup
    in place. It also puts the vault key in place when it is missing, or when `--with-key` is given.
  - It refuses while the server runs.
  - `tools/server.ps1 restore` wraps it. `docs/infrastructure/DISASTER_RECOVERY.md` covers moving to a new PC.
- **Client versions.**
  - The apps send `Sokoul-Client: <app>/<version> (<code>)`, and each session keeps the last value.
  - The control centre lists the versions in use, with a device count for each.
- **Signed updates.**
  - `server sign-update` writes a manifest under `<dataDir>/updates/<app>/`: version, code, size, SHA-256 and file
    name. It signs the manifest with the owner's update key (ECDSA P-256, a private file outside the repository).
  - `GET /api/updates/<app>` returns the manifest and its signature to any signed-in device;
    `GET /api/updates/<app>/file` returns the APK.
  - The Android app checks the manifest at launch, at most once a day, and from Réglages › Outils. Before handing the
    file to Android's installer, it verifies:
    - the signature, against the public key built into the app;
    - the SHA-256;
    - that the APK is signed by the same certificate as the installed app.
- **Release build.**
  - `versionCode` comes from `sokoul.version` in `gradle.properties` (1.2.3 → 10203).
  - Release signing reads `~/.sokoul-private/release-signing.properties`. It keeps the key the installed devices
    already trust, so `install -r` keeps working and no data is lost. Key rotation (APK v3.1) is left for later.
- **Web.** No service worker: the client is served `no-cache`, so a reload always gets the current version. Decision
  recorded.

## Not in this change

- **PC app self-update:** the PC app runs where the server runs; it shows that an update exists and the command
  `.\tools\install-desktop.ps1`.
- **Restoring from the cloud.** The account cloud has its own D1 backups (Cloudflare Time Travel).
