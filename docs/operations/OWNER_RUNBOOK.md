# Owner runbook

The owner's recurring tasks, in one place. The commands run in PowerShell, in the Sokoul folder.

## Every day (nothing to do)
- The server starts at boot (task "Sokoul server") and makes its own sealed backup once a day.
- `#/admin` (Centre de contrôle) shows state, alerts, members, providers, versions and backups.

## Once, after installing
1. `.\tools\server.ps1 backup` creates the first backup and its key.
2. `.\tools\server.ps1 export-backup-key -To E:\SokoulKey` copies that key to a USB drive. Keep the drive apart.
3. `.\tools\server.ps1 export-key -To E:\SokoulKey` copies the vault key too, as a second safety.
4. In `#/admin` › Domaine, enter the renewal date (2027-11-26). The page warns a month ahead.
5. Optional: `backup.copyTo=E:/SokoulBackups` in `%LOCALAPPDATA%\SokoulServer\server.properties`.
6. Scan the repository's history for secrets once: `gitleaks git --redact .` (CI scans new commits only).

## Inviting someone
1. Réglages › Compte › Inviter: enter their e-mail, then send them the code.
2. Add their e-mail to the Cloudflare Access policy (Zero Trust › Access › Applications › Sokoul › Policies).
3. Give them `docs/operations/USER_GUIDE.md`.

## Releasing a version
See `docs/releases/UPDATE_STRATEGY.md`: raise `sokoul.version`, build, then `server.bat sign-update`. Devices offer it
at their next launch. The server and web: `.\tools\install-server.ps1` (administrator).

## When something goes wrong
| Sign | Do |
| --- | --- |
| `#/admin` alert "no backup for 7 days" | `.\tools\server.ps1 backup`, then check the server log for "Daily backup failed" |
| A provider "fails often" | `#/admin` › Fournisseurs: cut it if it misbehaves, restore it later |
| A device lost or a key leaked | `#/admin` › Mode urgence › Déconnecter tous les appareils; change the keys concerned |
| Someone uses remote access who should not | Mode urgence › Couper l'accès à distance (can be reopened only from home) |
| The database is damaged, or a new PC | `docs/infrastructure/DISASTER_RECOVERY.md` |

## Every year
- Renew the domain sokoul.example before 2027-11-26 (DigitalPlat).
- Check the Cloudflare Access policy's list of e-mails.
