# Cloud accounts: your Sokoul account everywhere, PC on or off

## Why

The owner wants every member to find their history, resume points, My List, profiles and settings on any device,
each time they sign in, Netflix-style. The account server lives on the owner's PC today, and the PC cannot stay on.

## What changes

A small always-on "account cloud" on Cloudflare (Workers + D1, free plan), behind the same Cloudflare Access rule:

- **Stored there:** accounts, devices, invites, profiles, resume points, My List, alerts, settings (the existing
  `/api/sync` changes), and each user's keys, sealed with AES-256-GCM under a Worker secret (owner decision 2026-11-26: keys follow the
  account automatically on a new device, like the PC vault today; the trade-off is that control of the owner's
  Cloudflare account could reveal them).
- **Never there:** video, Real-Debrid or IPTV calls, streaming sites. Video always goes provider → the member's
  device. Real-Debrid allows one public IP at a time, so its key is used only by the member's own device.
- **Identity:** Cloudflare Access (one-time code by e-mail) for the web; for an app, a device token obtained by the
  existing link-by-code flow, stored hashed (SHA-256), revocable. No Sokoul passphrase in the cloud: PBKDF2 with
  310 000 rounds does not fit the free plan's 10 ms of CPU per request.
- **Apps:** sync with the cloud instead of the PC; keys typed on one device reach the user's other signed-in
  devices, and only theirs.
- **The PC server:** optional. It keeps home playback, live TV and the owner's tools; it reads the same accounts.

## Not in this change

- Moving the web catalogue off the PC (browser → TMDB directly): a later change.
- Paid plans: none. If the free daily D1 limits are hit, writes fail until midnight UTC; the apps keep working and
  sync later.

## Owner decisions (asked before doing)

- Deploying the Worker publicly (account.sokoul.example) and adding it to the Access application.
- `wrangler login` on the owner's Cloudflare account (the owner does it).
- Copying the existing accounts and history from `sokoul.db` to D1.
