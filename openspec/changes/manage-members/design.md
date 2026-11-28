# Design

- Migration 5: `ALTER TABLE invites ADD COLUMN email TEXT` (lower-cased; null for old invites, which remain valid on the host PC).
- `AccessGate.Decision.Allow` gains `email: String?` (from the verified payload only; never from the
  `Cf-Access-Authenticated-User-Email` header alone). The intercept stores it in a call attribute `AccessEmail`.
- Direct host loopback needs only the code. Other joins require a non-null verified Access e-mail equal to the invitation
  e-mail. An unbound invitation, missing claim or mismatch returns `403 invite_email_mismatch` without consuming the code
  or counting as a guessed code.
- Member removal runs in one transaction: `DELETE FROM users WHERE id = ? AND role = 'member'`; the relay drops that
  user's live streams (`StreamRelay` by session ids listed first).
- Passphrase change: verify current with `PassphraseHasher`, hash next, `UPDATE users`, `UPDATE sessions SET revoked_at`
  for the user's other sessions, in one transaction.
