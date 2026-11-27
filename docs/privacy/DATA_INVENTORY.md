# Data inventory

What Sokoul stores about the people who use it, where, for how long, and who can see it. Written from the code
(schemas in `server/src/main/kotlin/com/sokoul/server/Database.kt` and `cloud/migrations/`), 2026-11-27.

## Home server (the owner's PC, `%LOCALAPPDATA%\SokoulServer`)

| Data | Table | Content | Kept | Who reads it |
| --- | --- | --- | --- | --- |
| Account | `users` | Display name, role (owner/member), PBKDF2-SHA256 hash and salt of the passphrase, creation time | Until the owner removes the member | The person; the owner sees name, role and last activity |
| Devices | `sessions` | Hash of the session token, device name, creation, last use, expiry (30 days, sliding), revocation time, app version (`Sokoul-Client`) | Until revoked or expired; rows stay for the log of devices | The person (their devices); the owner sees counts and versions |
| Invitations | `invites` | Hash of the code, the invited e-mail, expiry (24 h), use time | Until used or expired | Owner |
| TV links | `device_links` | Hash of the device code, short user code, expiry (minutes) | Minutes | Nobody after use |
| Profiles | `sync_profiles` | Profile name, avatar number, kids flag, hash and salt of the profile PIN | Until deleted (a tombstone stays) | The account's devices |
| Resume points | `sync_resume` | Title id, season, episode, position, duration, finished flag, title, image | Until deleted | The account's devices only, **never the owner** |
| My list, alerts | `sync_my_list`, `sync_title_alerts` | Title ids, titles, images | Until deleted | The account's devices only |
| Service keys | `credentials`, `vault_keys` | The person's own keys (TMDB, Real-Debrid, IPTV, subtitles), sealed with AES-256-GCM; only a masked hint is ever shown | Until the person deletes them or is removed | Server code that uses them on the person's behalf; no route returns a value |
| Key loans | `key_loans` | Who lends which service to whom | Until withdrawn | Lender and borrower |
| Site policy | `provider_policy` | Owner's choice per provider | — | Owner |
| Admin log | `admin_log` | Time, action, target id (never an e-mail, key or viewing history) | 500 newest | Owner |
| Settings | `instance_settings` | Remote-access cut, domain renewal date | — | Owner |

Not stored:
- **Viewing history.** Only resume points and list items, for the person's own devices.
- **IP addresses.** The request log keeps status, method and path only, and stream paths are masked. It goes to the
  server's console, not to a file.
- **Precise location** and **e-mail addresses**, except the invited e-mail, which Cloudflare Access also checks.

In memory only: the provider use counts (24 h), the circuit breaker's pauses, and failed sign-in counters.

**Backups** (`backups\*.sokbak`) hold the whole database and the vault key, sealed with the backup key. They are kept
14 days (docs/infrastructure/BACKUP_POLICY.md).

## Account cloud (account.sokoul.example, Cloudflare Worker + D1)

The same account, session, invitation, link and sync tables, plus:
- `sealed_keys`: keys sealed with the Worker's `VAULT_KEY` secret;
- `provider_policy`.

Cloudflare Access holds the e-mail used to sign in (one-time PIN). Cloudflare keeps its own request logs under its
terms. D1 keeps 30 days of point-in-time history.

## On each device

The apps keep their own SQLite store with:
- profiles, resume points and the list (synchronised with the account);
- settings and caches of catalogue pages and images;
- the session token and service keys, stored like the app's other keys.

"Effacer l'historique de ce profil" and "Vider le cache du catalogue" (Réglages › Outils) erase them on that device.

## Outside services

What leaves the server for each provider is listed in `docs/providers/API_INVENTORY.md`. In short:
- titles searched and ids go to TMDB, AniList and MangaDex;
- links to unlock go to Real-Debrid, with the person's own token;
- the person's provider login goes to their own IPTV provider.

No analytics and no advertising SDK are present.
