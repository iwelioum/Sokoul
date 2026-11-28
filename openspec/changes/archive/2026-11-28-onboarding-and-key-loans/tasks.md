# Tasks

- [x] Migration 7 (`key_loans`, `instance_settings`) — check: DatabaseTest
- [x] `KeyLoans` + `Services.keyFor` used by catalog, debrid, subtitles, live — check: KeyLoansTest (borrower uses lent key, own key wins, take back, no re-lend, members only when on, cascade)
- [x] Routes loans/people/settings with permissions — check: KeyLoansTest routes
- [x] Web `#/welcome` with tiers and progress; join lands there — check: Chrome 1280 px
- [x] Web lending on a service page, borrowed state on cards, owner switch and list in Account — check: screenshot
- [x] docs/server.md, THREAT_MODEL, REGRESSION_REPORT — check: `:server:test`
