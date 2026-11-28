# Proposal

## Why

Phase 3 of the private-infrastructure plan (THREAT_MODEL A3, A4). The server serves streaming sites (PurStream,
Coflix, FStream, VoirDrama, AnimeSama) and the legacy sports streams to every account. Their rights are not
established. Once members join, the owner must decide, source by source, who may use them, and see why. TMDB's terms
also require an attribution the web client does not show.

## What Changes

- **Provider registry** (`server/.../Providers.kt`): one entry per outside service the server uses. Each entry has
  an id, a name, a kind, the rights basis (`licensed_api`, `own_subscription`, `unverified_site`), what is sent, and a
  terms link.
- **Access policy per source** (migration 6, `provider_policy`):
  - `off`: nobody;
  - `owner`: the owner only. This is the default for every `unverified_site`, so the owner's current use does not change;
  - `all`: every account.
- **Enforcement:**
  - `GET /api/play/versions` only asks the sources the caller may use;
  - `POST /api/play/start` re-checks the source (`403 source_disabled`);
  - the sports routes follow the `streamed` entry.
- **Owner routes:** `GET /api/providers` (registry + current access) and `PUT /api/providers/{id} {access}`. Only
  `unverified_site` entries accept a change.
- **Web:**
  - Sources page, owner only: a "Web sources" section with a three-way choice per site and the reason;
  - a Credits page (`#/credits`, linked from Account) with the TMDB notice and the other attributions.
- **Docs:** `docs/providers/PROVIDER_COMPLIANCE.md`, holding the statuses and the questions for a lawyer.

## Out of scope

- Moving the apps' providers onto the registry (`core` `ServiceCheck` / `ServiceGuides`).
- Circuit breakers and a shared TMDB key.

Those come in the next Phase 3 lot. Real-Debrid and IPTV are the member's own accounts and are not gated.
