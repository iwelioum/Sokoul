# Design

## Health

- **Database.** `SELECT 1` on the server's SQLite connection, with a 2 s budget.
- **Vault.** The key file is present and opens (`Services.vault`). A missing key degrades the server: stored keys
  cannot be read, but browsing still works.
- **Disk.** `File(dataDir).usableSpace`. Under 1 GiB the server is degraded, because backups and the WAL need room.
- **Circuits.** Playback's `CircuitBreaker` lists the hosts it holds open (names only: provider ids).
- **Answers.** Public `/health` shows the status only. The detailed body is owner-only, because free space and open
  circuits describe the home setup.

## Version

`API_VERSION = 1`, `MIN_CLIENT_API = 1`. The apps and the web start sending the header in this change. A client
without the header is treated as the current version, so the apps already installed keep working.

## Auto-start

S4U runs the task as the owner without a stored password, before anyone logs on. It reaches the internet (TMDB,
the tunnel) but not Windows file shares, which Sokoul does not use. The task runs
`%LOCALAPPDATA%\SokoulServer\app\bin\server.bat`, the copy `install-service` describes. The script installs nothing
when that copy is missing.
