# Design

- **One key resolver.** `Services.keyFor(userId, service)` returns the user's own key, or else the lender's key,
  or null. Catalog, debrid, subtitles and live TV read keys only through it, so every feature follows a loan and its
  end at once.
- **Tables.**
  - `key_loans(borrower_id, service, lender_id, created_at, PRIMARY KEY (borrower_id, service))`: one lender per
    borrower and service. Both user ids cascade on delete.
  - `instance_settings(name PRIMARY KEY, value)` holds `members_may_lend`.
- **Rules checked on lend.**
  - The service is a vault service.
  - The lender has their own stored key: no re-lending.
  - The borrower exists and is not the lender.
  - A member may lend only while `members_may_lend` is on.
  - An existing loan to the same borrower for that service from someone else is `409 already_lent`.
- **End of a loan.**
  - Deleting the lent key ends its loans in the same request.
  - Resolution also checks that the lender still has the key, so nothing stale is served.
- **Who sees what.**
  - The borrower sees who lent them the key.
  - The lender sees whom they lent it to.
  - The owner sees every loan.
  - No route ever returns a value or a hint of a lent key.
- **`GET /api/people`.** Lists the other accounts (id, name) so a lender can choose. It answers only to someone
  allowed to lend: the owner, or a member while lending is on.
