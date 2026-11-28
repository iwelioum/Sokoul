# Resilience: Sokoul keeps working when a piece is missing

## Why

Phase 5 of the private-infrastructure plan. Checked 2026-11-26:

- On the web, a row whose service fails shows an error box in the page. An optional block should go away instead.
- `/health` says `ok` without checking anything.
- The server starts only when the owner logs on to Windows, and nothing restarts it after a crash.
- The clients and the server never say which API version they speak.

## What changes

- **Web pages degrade quietly.** A row, a brand tile set or a followed-news strip that fails is removed. Only when
  every row of a page fails does the page show one message with Retry. The "missing TMDB key" first step is kept.
- **Health.**
  - Public `/health` checks the database and answers `{"status":"ok"|"degraded","version","api"}`. It returns 503
    when the database does not answer, so a monitor or the tunnel can see it.
  - The owner-only `GET /api/health` details each part: database, vault key, free disk space in the data folder,
    open circuit breakers and uptime. It never shows a key or a member's data.
- **API version.**
  - The server sends `Sokoul-Api: 1` on every answer and puts `api` in `/health`.
  - A client may send `Sokoul-Api: <n>`. A client older than the server's minimum gets `426 {"error":"client_too_old"}`.
  - Paths stay `/api/...`: every installed app already calls them. The header carries the version, not the path.
- **Starting at boot.** `tools/autostart.ps1` is run by the owner in an administrator PowerShell, because it changes
  system settings. It registers the task "Sokoul server" at startup, as the owner, with no password stored (S4U),
  through a keep-alive loop that starts it again 10 s after it stops (Task Scheduler's own restart only covers a
  failed launch). It can also stop the PC from sleeping on mains power. It shows what it will do and asks before
  each change.

## Not in this change

The control-centre screen (phase 6) reads `/api/health`, but is built there.
