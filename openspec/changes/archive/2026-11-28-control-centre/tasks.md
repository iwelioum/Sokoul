# Tasks

1. [x] Server: `admin_log` (migration 8), `Emergency` intercept, the `/api/admin/*` routes, logging of the owner's
       actions — check: AdminTest (member 403, cut and lift, revoke all, log without e-mail, domain alerts).
2. [x] Web: `#/admin` page and its link in the owner's settings; "Disponible à la maison" on the cloud — check:
       Chrome on the local server at 1280 and 390 px.
       - 2026-11-26: checked in Chrome on the web mock server (web/dev/mock-server.mjs) at 1280 px: alerts, status,
         emergency cut and reopen, sign out all (message kept after reload), log, owner-only link in Réglages.
         The 390 px check is not done: Chrome would not shrink its window.
3. [x] Full tests, REGRESSION_REPORT, JUDGE review.
4. [x] Install on the PC (`tools/install-server.ps1`, elevated) and check on the real server.
       - 2026-11-26: installed and restarted by the task. `/health` answers ok, and `/api/admin/overview` without a
         session gets 401. In Chrome on 127.0.0.1:25570, `#/admin` shows real figures: 1 account, 2 devices,
         192 GB free, 1 backup made 7 h ago. The domain date 2027-11-26 is saved: 365 days left, and it is logged.
         The emergency switches were not pressed on the live instance; AdminTest covers them.
5. [x] Providers in the control centre (the plan's "fournisseurs : état, quota, kill switch").
       - 2026-11-27: every registry provider is listed with its state (on, cut, resting, who may use a site) and its
         calls and failures over the last 24 h (`ProviderUsage`, in memory, by the hour). IPTV and the sports streams
         are not counted: their addresses are each user's own or go through the legacy backend.
       - Kill switch: a licensed service is on or off for everyone (`PUT /api/providers/{id}` with `off`/`all`;
         `owner` is refused for it). While off, `keyFor` returns no key, so every page degrades as when no key is
         set, and `ProviderGate` on the services' HTTP client refuses any call to its hosts. Sites keep off/owner/all.
       - Alert "providers_failing": at least 5 failures in a day and half the calls or more.
       - Quotas: the providers publish no remaining-quota figure the server can read, so the page shows the use, not
         a quota. Recorded as a limit.
       - Check: ProviderControlTest (host map, 24 h window, gate counts and refusal, owner switch, overview, log);
         `:server:test` 155 tests, 0 failures. Chrome on the web mock at 1280 px: the section, cutting TMDB, its log line.

