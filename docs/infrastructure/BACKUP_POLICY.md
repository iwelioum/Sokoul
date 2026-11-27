# Backup policy

How the home server keeps its data safe (openspec/changes/updates-and-recovery).

## What is saved

| Item | Where it lives | In the backup |
| --- | --- | --- |
| Accounts, sessions, invitations, sync data, stored keys (sealed), settings, admin log | `sokoul-server.db` in the data folder (`%LOCALAPPDATA%\SokoulServer`) | Yes |
| Vault key (opens the stored keys) | `vault.key` (`vault.keyFile`) | Yes, inside the sealed file |
| Backup key (opens the backups) | `backup.key` (`backup.keyFile`), beside the vault key | **No**: keep a copy apart |
| `server.properties` | Beside the data folder | No: a few lines, written again by hand (see DISASTER_RECOVERY.md) |
| Published updates (`updates\`) | Data folder | No: published again from the release build |

## When

- The server makes one backup a day by itself. It checks 2 minutes after it starts, then every hour, and writes a
  new file when the newest is older than 24 hours.
- `.\tools\server.ps1 backup` makes one at once, for example before an update.

## How it is protected

- A single file: `sokoul-server-<date>-<time>.sokbak`, in `<data folder>\backups`.
- It holds the database (`VACUUM INTO`, consistent while the server writes) and the vault key, sealed with
  AES-256-GCM under the backup key.
- A changed byte or a wrong key is refused. Nothing in the file reads without the backup key.
- The backup key is not the vault key. A stolen disk copy of the backups reveals nothing without the backup key,
  which the owner keeps on a separate drive.

## How many

- The 14 newest sealed backups are kept; older ones are deleted.
- Copies made by hand (`*.db`) are never deleted.
- With `backup.copyTo=E:/SokoulBackups` in `server.properties`, each backup is also copied to that folder (an external
  disk), which keeps its own 14. If the disk is unplugged, the copy is skipped and the server logs it.

## What the owner does once

1. `.\tools\server.ps1 backup` (this creates `backup.key` if it does not exist yet).
2. `.\tools\server.ps1 export-backup-key -To E:\SokoulKey` with a USB drive plugged in. Unplug it and keep it away from
   the PC.
3. Optionally, set `backup.copyTo` to an external disk.

The control centre (`#/admin` › Sauvegardes) shows the newest backup's age. It raises an alert when no backup is
newer than 7 days.

## Check

The restore was tested end to end on the built server, in a separate folder:
- a backup, then a restore that keeps the previous database aside;
- a changed file refused with `wrong_key_or_changed`;
- `BackupTest` (round trip to a new PC, tampering, retention, the copy folder).
