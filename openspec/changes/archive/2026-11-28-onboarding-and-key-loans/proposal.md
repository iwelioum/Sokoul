# Proposal

## Why

The owner's decision (2026-11-26): every member brings their own keys, so the tutorials must lead a newcomer from an
empty account to a working one. As a stopgap, someone may lend a key for a while, as long as the lender can take
everything back at any time. Nothing is lent by default; the owner does not plan to lend for now.

## What Changes

- **Getting started** (`#/welcome`, FR/EN): the services in three tiers.
  - Essential: TMDB.
  - Recommended: Real-Debrid, OpenSubtitles or Subdl.
  - Optional: the rest.
  - Each service shows its state (own key, borrowed from a named person, or missing), links to its existing
    step-by-step guide, and the page shows progress on the essential tier.
  - A new member lands there after joining; the home "first step" links to it.
- **Key loans** (migration 7: `key_loans`, `instance_settings`):
  - a user lends one of their own stored keys to one other account, for one service;
  - the server uses it only when the borrower has no key of their own, and the value never leaves the server;
  - the lender, or the owner, takes it back at any time, effective on the next request;
  - members may lend only when the owner turns on "Members may lend keys" (off by default). Turning it off ends every
    loan made by a member;
  - a borrowed key cannot be lent on; deleting an account or the lent key ends its loans;
  - lending Real-Debrid or IPTV shows a warning: the lender's account may be suspended or cut while the other person
    watches.
- **Routes:** `GET /api/loans`, `POST /api/loans`, `DELETE /api/loans/{borrowerId}/{service}`, `GET /api/people`,
  `PUT /api/settings/lending`.

## Out of scope

The PC and TV apps still read their own local keys. They use loans once they read keys from the server (Phase 4).
