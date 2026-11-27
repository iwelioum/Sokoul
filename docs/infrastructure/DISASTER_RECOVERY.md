# Disaster recovery

What to do when the home server's data is lost, damaged, or must move to a new PC. You need:
- a `.sokbak` backup (in `%LOCALAPPDATA%\SokoulServer\backups`, or the `backup.copyTo` disk);
- the backup key copy (`backup.key`, from `server.ps1 export-backup-key`).

## The database is damaged, on the same PC

1. In an administrator PowerShell, in the Sokoul folder:
   `.\tools\server.ps1 restore -From "$env:LOCALAPPDATA\SokoulServer\backups\sokoul-server-<date>.sokbak"`
2. The script:
   - stops the "Sokoul server" task;
   - checks the file's seal and the database's integrity;
   - renames the current database `sokoul-server.db.before-restore-<time>`;
   - puts the backup in place, then starts the task again.
3. Open `http://127.0.0.1:25570/health`, then sign in. Devices that signed in after the backup was made must sign in
   again.

A refused backup (`wrong_key_or_changed`, `database_damaged`) changes nothing: try the previous day's file.

## Moving to a new PC (or the old disk died)

1. On the new PC, install Java 17+, Git and the Sokoul folder (clone the repository).
2. `.\tools\install-server.ps1`, then `.\tools\autostart.ps1` as administrator (the task that starts the server at boot).
3. Write `%LOCALAPPDATA%\SokoulServer\server.properties` again. The usual lines are in `docs/server.md`: `lan`, the
   Access team and audience, `backup.copyTo`.
4. Restore, giving the backup key copy:
   `.\tools\server.ps1 restore -From E:\SokoulBackups\sokoul-server-<date>.sokbak -Key E:\SokoulKey\backup.key -WithKey`
   The server's first start in step 2 created a new, empty vault key. `-WithKey` replaces it with the one inside the
   backup, so every stored key works again. The new key is kept aside as `vault.key.before-restore-<time>`. Without
   `-WithKey`, the restore refuses (`vault_key_differs`) and changes nothing.
5. Copy `E:\SokoulKey\backup.key` to `%LOCALAPPDATA%\SokoulServer\backup.key`, so that the daily backups keep the same
   key.
6. Cloudflare: install `cloudflared` and log the tunnel in again (`.\tools\server.ps1 tunnel` prints the steps). The
   domain, Access and the tunnel's name do not change.
7. Check `#/admin`: state green, newest backup, members and devices.

## The vault key alone is lost

The newest backup holds it. Run the restore with `-WithKey`. The current vault key, if there is one, is kept as
`vault.key.before-restore-<time>`.

## What cannot be recovered

- Without `backup.key`, a backup does not open. Make the USB copy as soon as the first backup exists.
- Anything changed after the newest backup: at most one day.
- The account cloud (account.sokoul.example) is separate: its D1 database has Cloudflare's own point-in-time
  restore (Time Travel, 30 days).
