# Proposal

## Why

Phase 2 of the private-infrastructure plan (THREAT_MODEL S5). Today an invitation code works for whoever holds it,
the owner cannot see or remove members or revoke an unused invitation, and nobody can change a passphrase or sign out
every device. Needed before the first family member joins.

## What Changes

- Invitation bound to an e-mail: `POST /api/invites {email}`. Through Cloudflare, `POST /api/auth/join` requires the
  verified Access e-mail (claim `email` of the checked JWT) to match, else `403 invite_email_mismatch`. At home (no
  Cloudflare header) the person is at the PC: no e-mail check.
- Owner routes: `GET /api/invites` (pending: e-mail, expiry), `DELETE /api/invites/{id}`; `GET /api/members`
  (name, role, created, last seen, device count), `DELETE /api/members/{id}` (refused for the owner; cascades remove
  sessions, credentials, sync data — FKs are enforced).
- User routes: `POST /api/me/passphrase {current, next}` (re-auth, rate-limited, revokes every other session);
  `POST /api/sessions/revoke-others`.
- One `requireOwner()` helper for every owner route; a route-by-route permission test with two accounts.
- Web `#/account`: members, invitations (with the reminder to add the e-mail to the Cloudflare Access policy, which the
  owner does in the dashboard: no Cloudflare token on the server), password change, sign out everywhere else.

## Out of scope

`lan.subnets` (S4), `/link/start` per-address limit (S6), server-side kids PIN (S7): next lot of Phase 2.
