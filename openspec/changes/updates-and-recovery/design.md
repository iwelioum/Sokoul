# Design

## D1. Backup file
- Content: a ZIP of `sokoul-server.db` (made with `VACUUM INTO`, consistent while the server writes) and `vault.key`.
- Layout: `SOKBAK1\n`, then a 12-byte nonce, then the AES-256-GCM ciphertext and its tag. The magic is the
  authenticated data. A wrong key or a changed byte fails the tag check.
- File name: `sokoul-server-yyyyMMdd-HHmmss.sokbak`, so the control centre's date reading keeps working.
- Backup key: 32 random bytes in `backup.keyFile`, by default `backup.key` beside the vault key, owner-only.
  - It is not the vault key: a stolen backup without its key reveals nothing.
  - The vault key inside makes the backup enough to rebuild the server on a new PC.
- Schedule:
  - 2 minutes after start, then every hour, the server checks the newest backup and makes a new one when it is older
    than 24 hours.
  - It keeps 14 files and deletes the oldest `.sokbak` files only (never a `.db` made by hand).

## D2. Restore
- `server restore <file> [--key <backup.key>] [--with-key]`.
- It refuses when the configured port answers, because a running server would overwrite the file.
- Steps: decrypt in memory, write to a temporary file, run `PRAGMA integrity_check`, rename the current database to
  `sokoul-server.db.before-restore-<time>` (with its `-wal`/`-shm`), move the restored file into place.
- The vault key is written only when missing or with `--with-key`, and the old one is kept aside the same way.

## D3. Client versions
- Header `Sokoul-Client`, at most 64 characters of `[A-Za-z0-9 ./()_-]`; anything else is ignored.
- Migration 9: `sessions.client TEXT`.
- Written at most once per session, and again only when the value changes; checked in the session lookup that
  already runs.

## D4. Updates
- Manifest: a JSON object, returned as a raw string so the device verifies the exact bytes it got.
- Signature: SHA256withECDSA in base64, over the UTF-8 manifest bytes.
- ECDSA P-256 instead of Ed25519: Android below 13 has no Ed25519 without an extra library, and minSdk is 26.
- The public key is built into the app from `SOKOUL_UPDATE_PUBLIC_KEY` in the private keys file. With no key, the app
  never offers an update.
- Install:
  - The APK is saved under the cache folder and verified.
  - Then a `PackageInstaller` session is used, which needs `REQUEST_INSTALL_PACKAGES`. Android asks the user once to
    allow Sokoul to install apps, and shows its own confirmation.
- A version is offered only when its `versionCode` is higher than the installed one.
