# Update strategy

How a new version reaches each device (openspec/changes/updates-and-recovery).

## Versions

- One version for every app: `sokoul.version` in `gradle.properties` (for example `1.1.0`).
- The Android `versionCode` is derived from it: major × 10000 + minor × 100 + patch, so `1.1.0` is `10100`. The PC
  installer's `packageVersion` uses the same number.
- Raise the version before each release. Android refuses a code that is not higher, and the app never offers one.

## Signing

| What | Key | Where |
| --- | --- | --- |
| The APK | The certificate the owner's devices already trust | `~/.sokoul-private/release.keystore`, named by `release-signing.properties` (outside the repository). |
| The update manifest | ECDSA P-256 | Private key: `~/.sokoul-private/update-signing.p8`. Public key: `sokoul.key.update_public` in the private keys file, built into the app. |

The APK keeps the certificate already on the devices. A new one would make Android refuse the update unless the app
is uninstalled, which loses its data. Rotating the key (APK signature v3.1, `apksigner rotate`) is possible later
without an uninstall. It is not done yet.

A build without the private keys file (`tools/build-friend.ps1`) carries no update key and never offers an update.

## Publishing a version (owner, on the PC)

1. Raise `sokoul.version` in `gradle.properties`.
2. `.\tools\release.ps1 -Notes "What changed"` (add `-Optional` to only offer it). The script:
   - builds the APK with the private keys;
   - signs it (`server.bat sign-update`) into `%LOCALAPPDATA%\SokoulServer\updates\tv\` (the home server);
   - copies it to `cloud\updates\tv\` (not in git);
   - deploys the account cloud.

## Where devices look

Each device asks the server it is linked to: the account cloud (`account.sokoul.example`) for the TV and the tablet
today, or the home server. Both serve `GET /api/updates/tv` and `/file`, behind the session. On the cloud, the files
are static assets under `/_updates/`, which the Worker never serves directly (openspec/changes/forced-updates).

## Required versions

Every release is required unless `-Optional`. The signed manifest carries `minVersionCode`, and a device below it:
- shows only "Mise à jour obligatoire". Back does not leave it;
- downloads the version at once, checks it, and hands it to Android;
- never interrupts a video: the screen waits for the player to close;
- checks at launch and every 6 hours while it stays open.

Android allows no fully silent install for an app outside the Play Store the first time:
- Once per device: allow Sokoul to install apps. The update screen's button opens that setting.
- First update after an install by adb or by a file: Android asks for one confirmation.
- After that, Sokoul is its own installer of record. Android 12+ then updates it without asking
  (`USER_ACTION_NOT_REQUIRED`), and it opens again by itself.

## What the devices do

- **TV and tablet (one APK).**
  - At each launch and every 6 hours, the app asks its server (`GET /api/updates/tv`) with its session.
  - It checks the manifest's signature against its built-in key and offers only a higher version code.
  - Réglages › Outils › Mise à jour shows the state. Pressing it downloads the file and checks its size and SHA-256.
    Android then gets it only if it is this app, newer, and signed by the same certificate.
  - The first time, Android asks whether Sokoul may install apps. After that, Android shows its own confirmation for
    each update.
- **PC.** The row says a version exists. The owner updates with `.\tools\install-desktop.ps1`, on the PC where the
  server runs.
- **Web.** No service worker: the web client is served `no-cache`, so each load gets the server's current files.
  `.\tools\install-server.ps1` updates the server and the web client together.
- **Account cloud.** `npm run deploy` in `cloud/` (the Worker and the web copy it serves).

## Which versions are in use

Every request from the apps carries `Sokoul-Client: tv/1.1.0 (10100)` (or `tablet/…`, `pc/…`). The control centre
(`#/admin`) lists each version in use, with the number of signed-in devices on it.
