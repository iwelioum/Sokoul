# Design

## Emergency switch

`Emergency` holds `remote_off` in memory, loaded from `instance_settings` at start. A Plugins intercept, placed
after the network lock, answers 503 `{"error":"remote_off"}` to any request with a Cloudflare header
(`AccessGate.fromCloudflare`) while the switch is on. `/health` is answered too, so a monitor sees the cut. `PUT
/api/admin/remote {"off":false}` arriving through Cloudflare is refused by the same intercept: the switch is turned
back on from home or from the PC.

The cut sits after the network lock: through the tunnel a request without a valid Access token still gets 403
`access_denied`, one with a token gets 503 `remote_off`. It stops new requests only: a video already streaming
through the tunnel (only possible with `remote.video=true`, off by default) runs until it ends or is stopped with
"Déconnecter tous les appareils". The web client says "Sokoul est fermé à distance" for `remote_off`.

## Revoke all

`UPDATE sessions SET revoked_at=now WHERE revoked_at IS NULL AND id <> :current`, then
`relay.stopSessions(ids)`. The caller keeps its own session so the page does not lock its own owner out.

## Overview body

```
{ health: HealthDetail,
  alerts: [{ id, level: "warning"|"critical", days?: Int }],
  members: { total, devices, invites },
  backups: { count, newestAt? },
  domain: { renewBy?: "YYYY-MM-DD", daysLeft? },
  remoteOff: Boolean,
  log: [{ at, action, target? }] }   // newest 50
```

The alert ids are fixed (`domain_soon` at 30 days or fewer, `domain_expired`, `vault_missing`, `disk_low`,
`no_recent_backup`, `logins_locked`). The page writes the text in French and English.

## Log

`admin_log(id INTEGER PRIMARY KEY, at INTEGER, actor TEXT, action TEXT, target TEXT NULL)`. `target` holds an id
(member id, invite id, provider id) or a value such as `on` or `off`, never an e-mail. It keeps the newest 500 rows.
