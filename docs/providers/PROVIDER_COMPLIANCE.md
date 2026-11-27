# Provider compliance

What Sokoul may do with each outside service, and who decides. Source of truth for the server:
`server/src/main/kotlin/com/sokoul/server/Providers.kt`. The full list of services (apps included) is
`docs/providers/API_INVENTORY.md`. Nothing here is legal advice.

## Rights basis

| Basis | Meaning | Who may use it |
| --- | --- | --- |
| `licensed_api` | A public API used under its terms, with the user's own key | Every account, with its own key |
| `own_subscription` | The user's own paid account (Real-Debrid, IPTV) | Only the account that saved it |
| `unverified_site` | A site whose right to distribute what it shows is not established | Decided by the owner, per site |

## Unverified sites

| Id | Name | Default | What leaves the server |
| --- | --- | --- | --- |
| `purstream` | PurStream | owner only | title names |
| `coflix` | Coflix | owner only | title names |
| `fstream` | FStream | owner only | title names |
| `voirdrama` | VoirDrama | owner only | title names |
| `animesama` | AnimeSama | owner only | anime names |
| `streamed` | Live sports (through the legacy backend) | owner only | event ids |

The owner changes this in **Sources › Web sources** (`PUT /api/providers/{id}`): off, owner only, or all members.
The server never queries a site for an account that may not use it, and refuses to start a version
(`403 source_disabled`) if the site was closed after the list was made. A site added later, unknown to the
registry, gets the same default.

## Attribution

Shown on the web **Credits** page (`#/credits`):
- TMDB, with its required sentence: "This product uses the TMDB API but is not endorsed or certified by TMDB";
- TheTVDB ("Metadata provided by TheTVDB");
- TVmaze (CC BY-SA);
- AniList, MangaDex, OpenSubtitles, Subdl, fanart.tv, OMDb and ESPN.

The PC and TV apps carry the same notices in Settings › Credits.

## Account-cloud anime and manga catalogue

- AniList requests are on-demand catalogue queries only. Free-text search is not cached; the Worker does not download
  lists or mirror the provider catalogue. A Belgian legal review must decide whether offering this private catalogue
  and chapter-reader integration is permitted under AniList's non-complementary-service clause.
- MangaDex chapter requests include the scanlation-group relation. The web work page and reader credit MangaDex and
  display the group name, linking to its MangaDex page when its UUID is supplied.
- If a scanlation group requests removal, the owner records the request and adds its MangaDex UUID to
  `MANGADEX_BLOCKED_GROUPS` in `cloud/wrangler.toml`, then deploys and checks that its chapters no longer appear.
  The Worker omits blocked groups from the chapter list and refuses their chapter-page manifests. This list is
  public configuration, not a secret; it contains provider group IDs only.
- The Worker does not proxy MangaDex page bytes. The browser fetches approved image URLs directly from MangaDex.

## Questions for a lawyer (Belgium)

1. Private use of a streaming site within a closed circle of family and friends: is the user exposed under Belgian
   copyright law (CJEU *Filmspeler* C-527/15 and *Stichting Brein v Ziggo* C-610/15), and does relaying the stream
   through one's own server change that?
2. Sharing one's own IPTV or Real-Debrid account with family members: covered by those providers' terms?
3. Does the owner, by running a server for invited people, take on a provider's obligations (GDPR controller for
   members' data, hosting liability)?
4. Is a TMDB key used by a private multi-user server still "non-commercial personal use" under TMDB's terms?
5. Is Sokoul's private anime catalogue and MangaDex chapter-reader integration complementary to AniList, or does
   AniList's non-complementary-service restriction require an explicit agreement?

## Apps

An app signed in to an account reads `GET /api/providers/allowed` (every 5 minutes, kept when the server is
unreachable) and skips the sites the owner has not opened to that account, the legacy routes and Anime-Sama
included (`app/.../account/SourceAccess.kt`). Before the first answer a member gets no site and the owner all of
them. Signed out, the app is the owner's standalone install and asks every site. This is a rule the apps keep, not a
lock: a device can always reach a public site by itself, so the real control is which build and which account a
person is given.

## Resilience

The server pauses a site after 3 failures in a row for 5 minutes, then lets one try decide (`CircuitBreaker`);
the version list reports it as `unavailable` / `paused`.

## Decided

- 2026-11-26: every member brings their own keys; the owner's keys are not shared. A key may be lent, on purpose
  and for a while, and taken back at any time (`openspec/changes/onboarding-and-key-loans`).

## Next

- Move the apps' providers onto the same registry (`core` `ServiceCheck` / `ServiceGuides`).
