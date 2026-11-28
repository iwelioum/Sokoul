# Tasks

- [x] Migration 6 `provider_policy` — check: DatabaseTest version count
- [x] `Providers.kt` registry + `ProviderPolicy` (default, set, allowed) — check: ProviderPolicyTest
- [x] Versions and start filtered by policy; sports gated — check: test with an owner and a member
- [x] `GET/PUT /api/providers` owner only, only unverified sites changeable — check: permission test
- [x] Web: Sources › Web sources (owner), Credits page — check: Chrome at 1280 px (390 px not checked)
- [x] `docs/providers/PROVIDER_COMPLIANCE.md`, THREAT_MODEL A4, docs/server.md, REGRESSION_REPORT — check: `:server:test`

## Lot 2 — apps and resilience

- [x] `GET /api/providers/allowed` for every account — check: ProviderPolicyTest
- [x] Apps signed in to an account follow it (`SourceAccess`, web routes and Anime-Sama) — check: SourceAccessTest
- [x] App credits carry TMDB's required sentence and the other attributions — check: `:app:test`
- [x] Server circuit breaker on sites (3 failures → 5 min pause, one try) — check: CircuitBreakerTest
- [ ] Screen check of the app on a member account (no member yet)
