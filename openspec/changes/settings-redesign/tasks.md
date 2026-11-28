## 1. Lot 0 · Design validated

- [x] 1.1 Figma file "Sokoul — Réglages" (`FIGMA-FILE-KEY`): variables, components, boards 01–06, motion board, three prototyped flows. Owner approved on 2026-11-20 ("continue").

## 2. Lot 1 · Touch input fix

- [x] 2.1 `tvFocusable`:
  - ignore `PointerType.Touch` in `Enter`/`Move`;
  - clear hover on `Release`, cancel and focus loss;
  - no `lastWasMouse` on touch.

  Check: `TouchInputTest` (touch A, touch B, scroll, touch C → no row left highlighted; mouse hover still highlights and clears on exit; keyboard focus still moves).
  - Also: a tap no longer requests focus on hover-only pages, so nothing stays lit after the finger is up.
  - Done 2026-11-21: `TouchInputTest` 2/2, `SettingsTest` 12/12, `HomeFocusTest` 3/3, `InterfaceTest` 49/49.
- [x] 2.2 Device check on the Galaxy Tab S7 FE: Settings, two taps and a scroll, capture shows no lit row.
  - Done 2026-11-27, tablet held upright, touch only (USB, `install -r`):
    - Index, search, a result's page, Lecture with a scroll: nothing lit. The reached row shows its silver outline
      for 1.2 s, then nothing.
    - Faults found and fixed:
      - The menu button stayed lit after the menu closed: on a touch tablet the shell no longer falls back to it
        when a page asks for no focus (`NavShell`).
      - Back from a result's page did nothing: the page holder now takes the (unlit) focus again at each step, so the
        system Back reaches it (result's page → results → index).
      - Back to the results lit the result on touch: only the remote and keyboard get it focused again.
      - The reorderable list's hint spoke of the remote on touch: now "Flèches pour déplacer · touchez pour poser".
    - Reorder by touch: voe moved up with the arrow, then back to rank 3.

## 3. Lot 2 · Navigation model and layout

- [x] 3.1 `SettingsModel` with families, categories, pages, sub-pages, stable row ids, stack, breadcrumbs, focus memory. Check: `SettingsModelTest`.
  - `library/settings/SettingsModel.kt`.
  - Former pane ids map to the new categories, so App.kt and the renders keep working.
  - Live TV shown since task 5.3 (2026-11-26).
  - `SettingsScreen` now has the graphite canvas, silver light, title, profile header, two families and the glass panel. The existing pane content is distributed per category.
- [x] 3.2 `SettingsScreen` reads the model.
  - Done (found in place 2026-11-26): `WideSettings` (two panes, TV and tablet landscape), `UprightSettings` (index, pushed page,
    Back to the index), breadcrumb on tablet. Checked by `SettingsTest` and `SettingsModelTest`.
  - Two panes on wide windows, index and pushed page on tablet portrait.
  - Sub-pages render inside the panel.
  - Back pops one level.

  Check: `:app:renderScreens -PrenderMode=settings` against Figma boards 01–02, plus tablet captures in portrait and landscape.

## 4. Lot 3 · Shared components

- [x] 4.1 Choice row and anchored `GlassMenu` (focus on the saved value, Back cancels), switch row, reorderable list (move up/down, focus follows the item). Check: `SettingsComponentsTest`, render of the open list.
  - Done in `ChoiceRow`: on/off rows are a switch (`SettingsSwitch`); two other values swap in place; more values open a `Popup` + `GlassMenu` anchored to the row.
  - Check: `SettingsTest.aChoiceListOpensOnTheSavedValueAndBackLeavesItUnchanged`.
  - Reorderable list done 2026-11-26: `library/settings/ReorderList.kt`.
    - Remote and keyboard: OK picks the item up (lighter fill, "Haut et bas pour déplacer · OK pour poser"), Up and
      Down move it with the focus, OK or Back puts it down. Touch: a tap picks it up, arrows on the row move it.
    - Used for the source and hoster order (films and series, anime), replacing "Source N" / "Hébergeur N" lists.
      Saved at each move; nothing is hidden.
    - Check: `SettingsComponentsTest` 3/3. Google TV: PurStream moved to rank 1 then back to rank 2.
  - Settings panel scroll (`RoomyScroll`, a `BringIntoViewSpec`): the focused row keeps a row and a half from the
    panel's edges, so the next row is always in sight (it sat against the bottom rim on the Google TV).
- [x] 4.2 Tokens of D9 in `theme/Theme.kt`; focus lit edge on `PanelOption`. Check: render.
  - Done 2026-11-27. The tokens were already in `Theme.kt` (`Nacre.Canvas/Focus/FocusEnd/Ink`, `Glass.Dense/Silver`);
    the Settings canvas and the switch now read them instead of raw values.
  - `PanelOption(nacre = true)`: the focus is the nacre gradient (Focus to FocusEnd) with a lit top hairline, faded
    in over `PanelMetrics.FocusMs`. Used by every Settings row: categories, "Rechercher", rows, choice and switch rows,
    reorderable lists, search results, the upright profile card and Back. The rest of the app keeps its flat focus
    until the owner decides to extend it.
  - Check: Settings suites green; Google TV captures of a focused row and a focused category.

## 5. Lot 4 · Content migration

- [x] 5.1 Profile, Playback, Languages and subtitles, Display pages. Stored keys unchanged. Check: existing prefs tests and render.
  - Done 2026-11-27. Stored keys unchanged (`AudioIntent` and the other prefs keep their keys).
    - "Langues audio" moved from Playback to Languages and subtitles, as the navigation spec asks. A "Langues" group
      opens the page: "Langues audio" (summary, chevron), then "Sous-titres" (automatic). The preview and the look
      come after.
    - "Langues audio" is now a sub-page inside the panel (`settings/AudioLanguagesPage.kt`, `LocalSettingsNav`).
      The breadcrumb reads "Réglages › Langues et sous-titres › Langues audio", and the categories stay beside it.
      The full-screen `AudioLanguagesScreen` and its App.kt branch are removed.
    - The order is a `ReorderList`, which now takes `onRemove`: a lifted language is removed with Right (remote) or
      the cross (touch). One language always stays. The languages not chosen are listed below to add.
    - Back from a sub-page returns to its page, focus on the row that opened it. Opening a sub-page sends the focus
      into it: it fell to the profile card, where OK opened "Qui regarde ?".
    - Search: "pref-audio" now leads to Languages and subtitles › Langues.
    - Check: `SettingsTest.languagesShowTheWantedLanguagesAndOpenThemAsASubPage` (title, breadcrumb, focus in and
      back) and `audioLanguagesAreAddedMovedAndRemovedLikeHomeRows` (add, move, remove, one always stays).
      Settings suites green. Google TV: opened, focus on "Français", lifted (hint with "Droite pour retirer"), put down,
      Back on "Langues audio"; order unchanged.
- [x] 5.2 Content sources (onboarding cards and sheets), Advanced search (services, source order, hoster order as reorderable lists). Check: render of board 04.
  - Done 2026-11-27.
    - Content sources opens with a "Vos sources" group: the first launch's four cards (Chaînes TV, Real-Debrid,
      Sous-titres, Serveur Sokoul) as rows with their state (`SourcesPage.summary`; keys masked, as on the cards).
    - A press opens that card's guide directly (`SourcesScreen(initialGuide, onlyThis)`). Closing the guide returns to
      Settings › Content sources, focus on the row it came from (`SettingsScreen(initialRow)`).
    - The "Services" list below no longer repeats what the cards show.
    - The source and hoster orders were already reorderable lists (4.1).
    - Check: `SettingsTest.accountsShowEveryServiceAndTheWayToChangeThem` (rows, state, press). Google TV: real
      states shown; Real-Debrid guide opened, then Back on the Real-Debrid row.
- [x] 5.3 Live TV page absorbs `TvSettingsPanel`/`ProviderAccountPanel`; the TV gear opens it; Back returns to the TV page. Check: TV capture.
  - Done 2026-11-26, in the other direction from the line above: Settings › TV en direct holds the rows, and the
    TV page keeps its gear panel (one OK from the guide, which the owner uses while zapping).
    - `live/LiveTvSettings.kt` reads and writes the same stores as the TV page (zapping, favourites first, stream
      format, guide offset), so a change in one place shows in the other.
    - `LiveTvPane`: Zapping, Guide (favourites first, channel preview, organise), Provider (format, guide offset in
      half hours from −3 h to +3 h, subscription and guide). Format and offset only when the controls are unlocked
      (not a kids profile, parental code open); without a provider the page says to add one in Content sources.
    - "Organiser" and "Abonnement et guide" open the TV page's own panels; Back from them returns to Settings.
    - Search: "xmltv", "epg", "fuseau" find "Décalage du guide TV"; rows a device cannot show are never offered.
    - Check: `SettingsSearchTest` 8/8 (adds XMLTV → row focused, and the page without a provider). Google TV:
      the page with the real provider values; "Abonnement et guide" opened from Settings (active until 2 June 2027,
      28 549 channels); Back returned to Settings › TV en direct.
    - Left: Back from those panels focuses the category, not the row that opened them.
    - The margin fix of 4.1 should bring the help line at the foot of the page into view; not checked on screen yet.
- [x] 5.4 Interface language and Tools and maintenance; destructive actions confirm with Cancel focused. Check: render.
  - Done 2026-11-27:
    - The four maintenance actions (cache, source failures, watch history, display) no longer arm on a first press. Each
      opens a sheet over a scrim, centred on the window: the question, what goes, then "Annuler" (focused) and the
      action. The action is in plain words, monochrome, with no red.
    - Back or a tap outside cancels. The focus returns to the row, and the row says "Fait" for 2.5 s after the action.
    - `SettingsTest.maintenance` covers: one press only asks, Cancel is focused, Escape and Cancel leave everything,
      the action button does it.
    - Google TV: sheet captured on "Effacer l'historique" and "Réinitialiser l'affichage", both cancelled with Back.
- [x] 5.5 FR/EN labels in `Strings.kt`; old names recorded as aliases. Check: `TranslationsTest`.
  - Done 2026-11-27. Labels stay as `L(en, fr)` beside their rows, as in the rest of the app. `source.tsv` was
    regenerated (`tools/i18n-extract.py`).
    - The 40 new Settings texts are translated into es, de, it, nl, pt, tr and ar, appended to each catalogue.
    - The 6 keys that no longer exist were removed ("Press again to confirm", "Source {1}", "Hoster {1}"…).
    - The catalogues still lack 230 older texts each, outside this change.
    - Old and other names recorded as aliases: "sources et clés", "comptes" lead to Identifiants et clés API.
      "opensubtitles", "real-debrid", "m3u" and "serveur" lead to the new source rows (hidden when absent).
    - Check: `TranslationsTest` and the Settings suites green. `SettingsSearchTest` gets four new cases, and
      `everyIndexedRowIsOnItsPage` covers the source rows.

## 6. Lot 5 · Search

- [x] 6.1 `SettingsIndex` built from row definitions; normalisation and ranking of D7. Check: `SettingsIndexTest` ("buffer" → Stabilité de la lecture, "xmltv" → Décalage du guide TV, accents and case, hidden rows absent).
- [x] 6.2 Result opens its row; Back restores the query, scroll position and focused result; empty state. Check: render of board 06 and a tablet capture.

  - Done 2026-11-26 (phase 7 of the private-infrastructure plan):
    - `library/settings/SettingsIndex.kt`: 36 rows with FR/EN labels, group and aliases. Matching ignores case and
      accents. Ranking: exact label, label prefix, label word, alias, then contains. Rows a device or a kids profile
      does not draw are never offered.
    - `SettingsSearch.kt`: the search state, `Modifier.settingsTarget` (bring into view, then the focus on TV and PC or
      a 1.2 s silver outline on a touch tablet), and the panel (field, results with their path, recent results, and a
      "no setting matches" message with words to try).
    - `SettingsScreen.kt`: a "Rechercher" row above the categories (two panes) or at the top of the index (tablet held
      upright). Back closes the search; from a page opened by a result it returns to the results, focused on that result.
    - The buffer row is now labelled "Stabilité de la lecture" / "Playback stability"; "buffer" and "mémoire tampon"
      are aliases.
    - Check: `SettingsSearchTest` 6/6 (ranking, aliases, accents, every indexed row drawn on its page, result then Back,
      no result). `SettingsTest` 14/14.
    - Google TV (192.168.0.21), remote via adb, 2026-11-26:
      - "Rechercher", typing "buffer", the result "Stabilité de la lecture · Lecture › Image et son", then OK lands on the
        row, focused, inside the panel with its help line. Back returns to the results with that result focused.
      - Two faults found on screen and fixed: crossing "Rechercher" with the remote opened the keyboard (now only OK
        does), and the reached row sat cut at the panel's bottom edge (now brought into view with two rows of margin).
    - "XMLTV" → "Décalage du guide TV": done with 5.3.

## 7. Lot 6 · Motion

- [x] 7.1 Glint, sliding focus, card tilt, stagger and menu open per D8, with reduced-motion fallback. Check: `tools/tv-perf.mjs` on the Google TV, tablet capture video.
  - Done 2026-11-27.
    - Glint: one cool silver sweep (#C9CCD3, a third of the row wide), 450 ms ease-in-out, 120 ms after the nacre
      fill, each time a nacre row takes the focus (`PanelOption`). A white sweep could not be seen on the warm white.
    - Stagger: the groups of a page rise in turn (`RowGroup` + `LocalStagger`): 30 ms apart, 10 dp, 240 ms, only
      the drawing layer moves. Groups after the twelfth appear at once.
    - Menu open: choice lists and the confirmation sheet scale 0.96 to 1 from their top, in 160 ms
      (`PanelEntry.Pop`).
    - Reduced motion: `Platform.reducedMotion()` reads Android's animator duration scale. At 0, every one of these
      motions is skipped. The PC has no reliable switch to read, so it keeps its motion.
    - Not done, decided: the sliding focus would draw one shared shape over the panel, and the card tilt has no
      card left to tilt in Settings (the source cards are rows since 5.2). Both are left to a later change if wanted.
    - Performance, the same Settings walk on the Google TV (`dumpsys gfxinfo`):
      - before: 79 % janky frames, 81 ms median;
      - motion off: the same 79 %, so the slowness was already there;
      - cause: the full-screen silver light, a 13-stop radial shader redrawn at every frame (all slow frames were
        "slow issue draw commands"). Without it: 17 %.
      - The light is now painted once into a quarter-size image and stretched (`drawWithCache`), with the same look.
      - With the motion on: 9 % janky frames, 44 ms median.
    - Check: a 4 s screen recording on the Google TV shows the glint across "Lecture", the groups rising and the
      list opening. Settings and touch suites green.

## 8. Verification

- [x] 8.1 `./gradlew.bat :app:test` for the touched suites; `tools/build-tv.ps1`; install on the tablet and the Google TV; captures of the key states compared with Figma.
  - Done 2026-11-27. `:app:test` in full: 688 tests, 0 failures, 3 skipped (unchanged).
    - Release APK built with the private keys file and installed with `install -r` on the Google TV and the tablet;
      data kept.
    - Google TV (remote):
      - search to a row;
      - Live TV page and its panels, Back;
      - reorder;
      - Langues audio sub-page (focus in, lift, Back to its row);
      - Content sources cards to a guide, Back to the row;
      - confirmation sheet with Cancel focused;
      - motion recording and frame stats (7.1).
    - Tablet (touch, upright):
      - index, search, a result and Back, with nothing lit;
      - Langues audio sub-page by touch (back control "Langues et sous-titres", system Back);
      - confirmation sheet centred, nothing lit, a tap outside cancels.
    - The owner's settings are unchanged after the checks: source and hoster order restored, audio order untouched.
      "Demander au lancement" was switched on by a stray key during a check, and switched off again.

## JUDGE review — 2026-11-27

No critical finding. Fixed after the review:
- High: Back with a lifted item left the sub-page or the result page. The page's Back now runs after the focused row
  (`onKeyEvent`), so the list puts the item down first. Covered in `languagesShowTheWantedLanguagesAndOpenThemAsASubPage`.
- High: a TV panel asked from Settings could reopen on a later visit to TV. `setSection` clears it for any other section.
- High: two quick guide-offset changes could shift the stored guide twice. `setGuideOffsetMinutes` is synchronized.
- Medium: the tablet index said "Tout est connecté" with a source card missing; it now counts the cards.
- Medium: Left then Right inside a sub-page closed it; focusing the category already shown no longer selects it.
- Medium: the source rows built a new HTTP client each time; they reuse the app's small client.
- Low: `App.kt` line endings restored to CRLF; the maintenance test renamed.

Left as recorded deviations:
- the rows are indexed by hand (`SettingsIndex`), not declared once as data; `everyIndexedRowIsOnItsPage` guards it;
- the live subtitle preview also stays in the TV panel;
- Back to the results restores the focused result, not the scroll position;
- the stagger plays for the first 13 groups;
- the confirmation sheet's position on the PC window is not checked by hand (Popup anchored at the window's corner).

