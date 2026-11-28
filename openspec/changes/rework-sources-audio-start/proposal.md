# Proposal

## Why

Sokoul judges a version's audio in two different ways: the ranking (`VersionRanking.rank`) knows the proven language of a file and the foreign-dub rule added by PRs #5 and #6, while the public `VersionRanking.heard` used by source preferences and the mid-play upgrade offer does not. Once a version plays, a missing French track still stops it and opens another one, up to four times, and the PC and the TV pick audio tracks with different rules (the TV has no "Original" rule and no fallback). A French-preferring viewer saw a MULTI release of *Inception* start in English, and the cause is not yet known. This change follows the implementation book `docs/design/Sokoul-refonte-sources-audio-lecture.md` (revised after PRs #5/#6) and the two source audits.

## What Changes

- Trace each start step in debug builds (audio preference, tracks exposed, track picked and why, every engine stop and its cause) and reproduce the *Inception* case into a deterministic test.
- One active attempt per play request: late responses and callbacks of a superseded attempt have no effect. A double Play or an episode change activates a single attempt.
- **BREAKING (behavior)**: once a version is active, a missing preferred language no longer stops it to open another version. The language check that may move to another version only runs while the version is being prepared. After activation, the player offers "French unavailable · Listen in <language>" next to "See versions".
- A single audio evaluation (`AudioMatch`) shared by the ranking, source preferences, the mid-play upgrade offer and the language checks of the session.
- A single track-picking rule shared by the PC (libVLC) and the TV (Media3): user choice in the session, then the wanted languages in order, then an "Original" track consistent with the work's original language, then the fallback. The PC prepares the media paused until the track is set, within a bounded budget.
- Kept from PRs #5/#6: a version picked by hand that fails shows its own error; foreign dubs rank after plain releases when the original is wanted; the upgrade offer never opens a version by itself.
- Out of scope for this pass, recorded as open tasks: aggregation and caches (lot 3: search services, merging, `INSTANT`, samples, French-search cache split) and screens, settings and migration (lot 4).

## Capabilities

### New Capabilities
- `playback-audio-selection`: how a version's audio is judged against the viewer's preference, and which audio track the player selects on PC and TV.
- `playback-start-session`: how a play request becomes one active version, what may reopen or replace it, and how failures and manual choices are reported.

### Modified Capabilities
<!-- None: no existing spec covers playback. -->

## Impact

- Code: `app/src/main/kotlin/com/sokoul/pc/playback/sources/` (new `AudioMatch.kt`, `VersionRanking.kt`, `SourcePreferences.kt`, `SourceRules.kt`), `playback/session/` (`PlaybackSession.kt`, `PlayModels.kt`, `StartClock.kt`), `desktop/player/AudioChoice.kt`, the PC `DesktopPlayer.kt` and the TV `tv/src/main/kotlin/com/sokoul/desktop/player/DesktopPlayer.kt`, `desktop/data/DesktopPrefs.kt` (no change to stored values), `playback/ui/PlayerScreen.kt` and `i18n/Strings.kt`.
- Platforms: Windows PC and Android TV. `AudioMatch` is pure Kotlin and is compiled into the TV by `syncShared`.
- Tests: new `AudioMatchTest`; updated `PlaybackTest`, `AudioChoiceOriginalTest`, `SourceRulesTest`, ranking tests.
- No backend, storage or settings migration in this pass.
