# Known limitations

What does not work, or is not checked, as of 2026-11-27. Each item says whether it was seen in the code, tested,
or assumed.

## Availability
- **The service depends on one PC.** If it is off, asleep or offline, the web and the apps cannot reach the home
  server; the account cloud (account.sokoul.example) still signs in and syncs. The PC-off check is listed in the
  owner runbook. (Seen in the code.)
- **Remote video goes through Cloudflare only for Real-Debrid and IPTV.** Those are direct links to the person's own
  provider; other sources play at home only (`remote.video=false`, Cloudflare's terms). (Seen in the code and tested.)

## Updates and backups
- **The PC app does not update itself**: it says a version exists; the owner runs `.\tools\install-desktop.ps1`.
  (Seen in the code.)
- **The APK signing key** is the one the devices already trust, a debug-type key kept in `~/.sokoul-private`. Rotating
  it (APK v3.1) is possible later without uninstalling. (Seen in the code.)
- **An update on a device** goes through Android's own installer; Google TV and the tablet have not yet installed one
  through it (the end-of-plan check). (Not checked yet.)
- **Backups** stay on the same disk unless `backup.copyTo` names another; the backup key must be copied to a USB drive
  by the owner. (Seen in the code.)

## Providers
- **No remaining quota is shown.** The providers publish none the server can read, so the control centre shows calls
  and failures over 24 h. IPTV and the sports streams are not counted. (Seen in the code.)
- **The kill switch acts on the server's calls** (web, sites, the server's TMDB key). The PC and TV apps call TMDB,
  Real-Debrid and subtitle services directly with the person's own keys, so a cut does not stop those. (Seen in the
  review.)
- **Unverified streaming sites** are off or owner-only by default. Their legal status is for the owner and a lawyer to
  decide (`docs/providers/PROVIDER_COMPLIANCE.md`). (Seen in the code.)

## Interface
- **Settings rows are indexed by hand** for the search (`SettingsIndex`), with a test that every indexed row exists.
  (Tested.)
- **Back to the search results** puts the focus back on the result, but not the scroll position. (Seen in the review.)
- **The confirmation sheet on the PC window** was not checked by hand, only by tests. (Not checked.)
- **About 230 older texts** per language are not translated yet. They show in English or French. (Tested by
  `i18n-check.py`.)
- **Reduced motion** follows Android's "Remove animations"; the PC keeps its motion. (Seen in the code.)

## Security
- **CI scans only new commits for secrets.** The history before CI was not scanned with gitleaks; run it once by hand
  (owner runbook). (Seen in the CI file.)
- **No member account exists yet**, so a member's screens were checked with tests and the mock server only.
  (Not checked on a real member.)
