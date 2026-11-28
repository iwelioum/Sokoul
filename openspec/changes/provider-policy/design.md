# Design

- **Default `owner` for unverified sites.** It keeps the feature for the owner as today (rule: an existing feature
  changes only on the owner's decision) and closes it to members until the owner chooses. An unknown source name
  (tests, a new site) is treated as `unverified_site` with the same default, so a new site never reaches members
  unnoticed.
- **Storage.** `provider_policy(provider TEXT PRIMARY KEY, access TEXT CHECK (access IN ('off','owner','all')),
  updated_at INTEGER)`. A missing row means the registry default.
- **Ids.** A source's `name` lower-cased (`purstream`, `coflix`, `fstream`, `voirdrama`, `animesama`), plus
  `streamed` for sports. Real-Debrid (`WebDebrid.NAME`) is skipped by the policy: it is the caller's own account.
- **Checks.** `versions` filters the list before any network call. `start` re-checks, because the owner may have
  turned a source off after a member listed versions.
- **Credits.** TMDB's terms ask for its logo or name and the sentence "This product uses the TMDB API but is not
  endorsed or certified by TMDB". The page is shown in FR and EN.
