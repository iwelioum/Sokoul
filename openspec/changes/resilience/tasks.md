# Tasks

1. [x] Server: `/health` with the database check, `api`, 503 when degraded; owner `GET /api/health`; `Sokoul-Api`
       header and 426 `client_too_old` — check: ServerTest (9 tests) 2026-11-26.
2. [x] Web: failed optional blocks removed, one page message when all rows fail; `Sokoul-Api` sent — check: Chrome
       with a failing row (mock server): one failing row disappears silently; with `MOCK_ROWS_FAIL=1` one
       message with Retry. Checked through the DOM (screenshots timed out) 2026-11-26.
3. [x] Apps: send `Sokoul-Api: 1` (SokoulAccount, sync) — check: AccountTest (22). A 503 `degraded` server is still accepted as Sokoul.
4. [x] `tools/autostart.ps1` (owner, admin PowerShell): startup task S4U + restart, optional no-sleep on mains. Parse-checked; to be run by the owner.
5. [x] Account cloud: `Sokoul-Api` and `api` in `/health` too — check: npm test (41); `/health` checks D1.
6. [x] Full tests, REGRESSION_REPORT, JUDGE review — 2026-11-26, findings fixed (see REGRESSION_REPORT).
7. [x] Owner, done on the owner's request, with the owner confirming the UAC prompts (2026-11-26):
       `tools/install-server.ps1` put the copy in %LOCALAPPDATA%\SokoulServer\app, `autostart.ps1 -Yes` created the
       task (S4U, keep-alive) and set no sleep on mains. `/health` ok. Killed with `taskkill /F` as administrator, it
       came back with a new process in about 10 s.
