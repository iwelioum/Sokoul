# Control centre: the owner sees and steers the instance from one page

## Why

Phase 6 of the private-infrastructure plan. Today the owner's tools are spread out: members and invites sit in
the account page, sites in the sources page, health in `GET /api/health`. Nothing warns before the domain runs
out, and nothing lets the owner cut remote access in an emergency.

## What changes

- **One page for the owner, `#/admin` ("Centre de contrôle"),** in the web client's monochrome design. A member
  never sees it, and the server refuses its routes to a member. It shows:
  - **État:** the parts of `GET /api/health` (database, vault key, disk, sources resting), version, API, uptime.
  - **Alertes:**
    - days until the domain must be renewed (a date the owner types, stored on the instance);
    - sign-in names locked after failed passphrases (a count);
    - vault key missing, low disk, no backup in the last 7 days.
  - **Membres et appareils:** members, active devices per member, pending invites (counts), with a link to the
    account page that manages them.
  - **Sauvegardes:** the newest backup's date and how many there are (names only), plus the command to make one.
  - **Mode urgence:**
    - "Couper l'accès à distance": every request that arrives through Cloudflare gets 503 `remote_off`. Home and
      the PC still work, and the switch can only be turned back on from home.
    - "Déconnecter tous les appareils": revokes every session of every account except the owner's current one, and
      stops their streams.
    - Both ask for confirmation.
  - **Journal:** the owner's own actions on the instance (invites, removals, sites, lending, emergency switches,
    domain date): when and what, with ids and never e-mails, keys or viewing history.
- **Server:** `GET /api/admin/overview`, `PUT /api/admin/domain`, `PUT /api/admin/remote` and
  `POST /api/admin/revoke-all`; table `admin_log` (migration 8).

## Not in this change

- Client versions per device: sessions do not record one yet. It comes with the update manifest (phase 8).
- Per-provider quotas: the registry has no live counters yet. The page shows the resting sources only.
- The account cloud: the page is PC-only. On the cloud it shows "Disponible à la maison".
- No viewing history of members and no precise location, by design (privacy).
