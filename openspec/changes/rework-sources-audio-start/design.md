# Design

## Context

Source of the work: `docs/design/Sokoul-refonte-sources-audio-lecture.md` (implementation book, revised after PRs #5/#6) and the two source audits of 2026-11-17. This pass implements lots 0–2: trace and reproduce, stabilise the session, unify audio evaluation. Lots 3 (aggregation, caches, search services) and 4 (screens, settings, migration) stay as open tasks.

The book names mpv for the PC: the PC engine is libVLC through vlcj (`app/.../desktop/player/DesktopPlayer.kt`), the TV engine is Media3 (`tv/.../desktop/player/DesktopPlayer.kt`). Both sit behind `PlayerEngine`/`VlcEngine` (`playback/session/Playback.kt`); the TV compiles the same session code.

Code reading (commit `3b51af7`):
- `VersionRanking.rank` holds the complete audio rules (proven language from `SourceFact`, foreign-dub marker, MULTI with French evidence). The public `VersionRanking.heard` holds an older copy without them; `SourcePreferences.rank` (group key) and `PlaybackSession.offerUpgrade` use that copy.
- `PlaybackSession.watch` checks the language once tracks appear, after the first image, and on `lacksWantedLanguage` stops the playing version and returns `WrongLanguage`, so `run()` opens another one (up to `MAX_LANGUAGE_MOVES` = 4). This is the only path that replaces an active version for a non-failure reason. `offerUpgrade` only offers.
- The PC picks the audio track in `refreshTracks` with `AudioChoice.pick`/`pickOriginal` while the stream already plays. The TV only sets `setPreferredAudioLanguage`; it has neither the "Original" rule nor the English fallback.
- `PlayerEngine.preview` opens a stream with the sound held, and `endPreview` releases it without reopening (used by live previews). Both engines implement it and respect the viewer's own mute.

## Decisions

### D1. One audio evaluation: `AudioMatch` (pure, shared)
New `app/src/main/kotlin/com/sokoul/pc/playback/sources/AudioMatch.kt`, without AWT/VLC/Android imports, so `syncShared` compiles it into the TV.
- `AudioMatch.verdict(v, prefs, frenchSystem, fact)` returns `AudioVerdict(language, proof, foreignDub, heard)`, where `heard` is the wanted-language rank used by sorting (lower is better), `language` the language believed after the dub rule, and `proof` = `Observed` when a past viewing recorded it, `Announced` when only the name says it, `Unknown` otherwise. Its rules are exactly those of `VersionRanking.rank` after PR #6, moved, not changed.
- `VersionRanking.rank`, `VersionRanking.heard`, `SourcePreferences.rank` and `PlaybackSession.offerUpgrade` call it with the same `fact`. `VersionRanking.heard(v, prefs, french, fact)` stays as a thin delegate so existing callers and tests keep compiling.
- `SourcePreferences` group key uses `verdict.heard`, `verdict.language` and `foreignDub` (not the raw name language): a dub and a plain release are no longer in the same group, while two routes with the same verdict still are.

### D2. One track-picking rule: `AudioMatch.pickTrack`
`pickTrack(tracks, wanted, originalLanguage)` replaces the decisions of `AudioChoice.pick`/`pickOriginal` (which become delegates). `AudioChoice.languageOf`/`matches` keep recognising languages in labels. Order:
1. `wanted` non-empty (French): first track in a wanted language, skipping commentary/audio-description labels when a main track exists; else English as today.
2. Original wanted: a main track in the work's `originalLanguage` when known; else a track labelled Original/VO that is not French; else, in a file with French, the first non-French track; else null (engine default).
A track chosen by the viewer in the session always wins (`audioChosenByUser` on PC, an override flag on TV).

The work's original language reaches the players through a new `StreamRequest.originalLanguage` (never persisted or logged), filled by the session from a new `originalLanguage: suspend (PlayRequest) -> String?` constructor parameter wired in `App.kt` to `catalog.details(kind, id)?.originalLanguage`.

TV: `refreshTracks(Tracks)` builds the same `(id, label)` list it already shows, calls `pickTrack` once per media while the viewer has not chosen, and applies the result with the existing `choose(C.TRACK_TYPE_AUDIO, id)` (`TrackSelectionOverride`). A flag per media prevents re-applying at every `onTracksChanged`.

### D3. Hold the sound until the track is set; language moves only before activation
`attempt()` opens non-live versions with `engine.preview(...)` (sound held) instead of `play`. After the first image, it waits up to `PlaybackBudgets.trackMs` (3 s) for the audio track list. Then:
- automatic attempt, French wanted, tracks named and none French, another plausible version left (`lacksWantedLanguage`): stop and return `WrongLanguage` **before** `Phase.Playing`, still bounded by `MAX_LANGUAGE_MOVES`;
- otherwise `endPreview()`, `Phase.Playing`, and the version is active.
`watch()` no longer stops an active version for language. Tracks that appear only after the budget, without the wanted language, set `languageNotice` (the language heard) and the player shows "French unavailable · Listen in <language>" with "See versions". The proven language is still recorded through `SourceMemory.noteGood`.

Why `preview` and not a paused start: libVLC and Media3 already implement it, it keeps the picture and the buffering going, and the session's first-image check (`playing && timeMs > 0`) is unchanged.

### D4. One activation per request
Existing guards already scope work: `restart()` cancels the previous `job` before launching, statuses only count for their `session` id, and search updates only re-rank `versions`. No new attempt id is added; tests pin the behaviour (double restart, late search update while playing, picked version failing).

### D5. Tracing (lot 0)
`StartClock.note` records, for each attempt: the audio preference and engine language, the track list, the picked track and its rule, and every engine stop with its cause. `StartClock` is already shown by the debug tools and holds no URL or key.

### D6. Any language, decided by the work's original language (supersedes the French shortcut of D1–D3)
D1–D3 were first implemented with a shortcut: the engine looked for `"fr"` or "the original", and the original was "not French" (PR #2/#5/#6). The book (sections 3 and 7) asks for any language. Decision:
- **Intent.** `AudioIntent(languages, fallback, subtitles)`: an ordered list of ISO 639-1 codes in which `"original"` may appear (for instance `[fr, original]`, `[it, original]`, `[original]`, `[ja, en]`), a fallback when none matches (`Ask` or `EngineDefault`), and subtitles (`Off`, `Auto` = the interface language when the audio heard is another one, or an explicit code). Stored as `play.audio_languages`, `play.audio_fallback`, `play.subtitle_mode`.
- **Original = the work's language.** `TmdbInfo.originalLanguage` (already passed as `StreamRequest.originalLanguage` and the session's `workLanguage`) resolves `"original"` to a code. Only when it is unknown do the PR #5 heuristics apply (a track labelled Original/VO; in a file with the first wanted language, another track).
- **A version's languages.** The codes its name declares (`announcedAudio`), plus what its label implies: VF → `fr`; VO/VOSTFR → the work's language; MULTI → `fr` and the work's language (French release naming). A past viewing (`SourceFact.codes`, the track languages heard) replaces them. Proof: observed, declared, implied by the label, unknown.
- **Ranking.** `heard` = the position in the intent of the first entry the version's languages satisfy; a version that declares languages without any wanted one ranks after those that may have one; unknown in between. A version declaring languages but not the work's language is not "original" (replaces the "two non-French languages" dub rule when the work's language is known).
- **Tracks.** `pickTrack(tracks, intent, workLanguage)`: the viewer's choice in the session, then each intent entry in order (main tracks before commentary/description), then the fallback. `EngineDefault` releases the sound on the engine's track as before. `Ask`, when named tracks prove every wanted language absent after pre-activation alternatives, keeps the picture playing with sound held and shows the existing language notice. "Keep Watching" calls `listenAnyway()` to release sound without reopening; "See Versions" keeps its existing action. The watch loop treats this pre-activation notice as already checked, so accepting it does not show it again. Settings expose both fallback modes below the ordered languages, preserving the mode when languages change. Empty, unnamed or late tracks do not prove a missing language and keep the existing activation behaviour.
- **Session.** "Wanted language missing" = every track named and none in any intent entry. Language moves before activation and the notice after it use that, for any language: "No Italian audio · Playing in English".
- **No restriction.** The intent only orders. Every version and every track stays listed and selectable whatever the system or interface language.
- **Migration** (once, keeps the old key): `Vf` → `[fr, original]`; `Multi` → `[fr, original]`; `Vo` → `[original]`; `Vostfr` → `[original]` with subtitles `fr`; `System` → `[<system language>, original]` (just `[original]` when the system language is the work's one at play time). `play.sub_pref = Off` → subtitles `Off`, else `Auto`.

### D7. Forget source failures (handoff Card 2)
Settings > About exposes the existing two-press confirmation pattern for "Forget source failures". The action uses the same `SourceMemory` instance as playback, clears every failure and expiry across titles, preserves observed language, height and audio codes, and persists only when a fact changes. It does not clear source metadata or change ranking preferences.

### D8. Quality and size labels describe preferences (handoff Card 3)
The quality and size settings read "Prefer quality up to" and "Prefer size up to", with equivalent French and catalogue translations. These are ranking preferences, not exclusion limits; ranking, stored values and available versions stay unchanged.

### D9. Optional wanted-language source filter (handoff Card 4)
The source browser starts its language row with "Your languages", an opt-in toggle. The session delegates membership to `AudioMatch.verdict` with the ordered audio intent, remembered facts and work language. It intersects existing filters, shows its matching count within the selected provider/account scope, and resets with the other filters or a new search revision. VF/MULTI/VOSTFR/VO remain descriptions and existing filters; no version is hidden by default.

### D10. Built-in search service selection (handoff Card 6)
Playback settings expose Torrentio and Comet through their existing SourceAddon labels and ON/OFF rows. DesktopPrefs.searchServices reads the same DesktopDebrid.SERVICES key with DebridAddons.parse, defaults to both when absent and writes enum names separated by commas. The final active row offers On only so the displayed value cannot contradict the saved selection; the preference setter also ignores empty sets. Fresh searches continue to use DesktopDebrid.services(), without a second configuration or migration. Existing query-cache results stay available until the source search is refreshed; this card does not change cache invalidation.

## Risks
- Holding sound up to 3 s after the first image on files whose tracks are slow to describe: bounded, and the picture already shows.
- Removing language moves after activation may leave an English start for a French viewer when tracks are described late; the notice gives a one-press way out, which the book prefers over silent reopening.

## Out of scope (open tasks)
Lot 3: search services and their settings, merge invariant to arrival order (`DebridStreams.enrich` dub marker), `INSTANT`, samples (`DesktopRanker.tooSmall`), regex compilation in `ReleaseName`, `frenchSearch`, cache clearing. Lot 4: settings screens, migration, French filter including MULTI.
