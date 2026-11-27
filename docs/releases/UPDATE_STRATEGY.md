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

1. Raise `sokoul.version`.
2. Build: `$env:SOKOUL_KEYS_FILE="$HOME\.sokoul-private\tv-keys.properties"; .\gradlew.bat :tv:assembleRelease`
3. Publish it on the home server:
   ```
   & "$env:LOCALAPPDATA\SokoulServer\app\bin\server.bat" sign-update --app tv `
       --apk build-output\tv\outputs\apk\release\tv-release.apk --version 1.1.1 `
       --key "$HOME\.sokoul-private\update-signing.p8" --notes "What changed"
   ```
   The file and its signed manifest go to `<data folder>\updates\tv\`. The previous file is removed.

## What the devices do

- **TV and tablet (one APK).**
  - At each launch, the app asks the home server (`GET /api/updates/tv`) with its session.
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
