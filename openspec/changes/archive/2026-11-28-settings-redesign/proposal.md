# Proposal

## Why

Settings are hard to use. Eight flat categories sit at fixed 1920-px positions with no tablet or portrait layout. Sub-pages replace the whole screen in a different style (pill rows, flat background, `SectionPill`). Choices cycle on every press instead of offering a list. About 44 rows read "Source N / Hébergeur N". Some settings appear twice (live preview, service status), resets are scattered and labels are technical (TMDB, Torrentio, XMLTV, Mainapi, "Sokoul server address" in English only). TV-only settings live behind the TV page gear.

On the touch tablet, touching or scrolling leaves several rows lit. `tvFocusable` (`ui/Focus.kt`) marks a row hovered on any pointer `Move`, including touch, and only `Exit` clears it. A finger released inside the row never sends `Exit`, and focus loss reports `isFocused || hovered`.

The owner's brief `docs/design/Sokoul-refonte-reglages.md` and the validated Figma file "Sokoul — Réglages" (https://www.figma.com/design/FIGMA-FILE-KEY) define the target: two families ("For this profile" / "For this device", after Formuler MYTVOnline 4), the player audio panels' glass and focus material, one navigation stack, choice lists, reorderable priorities, search with aliases and four motions.

## What Changes

- **Touch input fix (first, independent):** pointer hover ignores touch pointers. Transient hover clears on release, cancel and focus loss. A touch never sets `FocusSource.lastWasMouse`.
- **Settings model:**
  - families → categories → pages → sub-pages, with stable ids for destinations and rows, a navigation stack, breadcrumbs and restorable focus;
  - sub-pages (home rows, audio languages, interface language, credentials) open inside the right panel instead of replacing the screen.
- **Layout:** two panes on TV, PC and tablet landscape; a category index then a pushed page on tablet portrait (`Form.tablet` and orientation).
- **Components:**
  - a choice row opening an anchored `GlassMenu` replaces cycling `ChoiceRow`;
  - a visible switch;
  - one reorderable list for audio languages, source priority and hoster priority;
  - the focus "lit glass edge".
- **Content:**
  - eight pages in two families;
  - "Content sources" reuses the onboarding source cards and sheets;
  - "Live TV" absorbs `TvSettingsPanel` and `ProviderAccountPanel`, and the TV gear opens it;
  - tools and maintenance are grouped;
  - plain FR/EN labels, with the old names kept as search aliases.
- **Search:** an index built from the same row definitions. FR/EN labels and aliases, accent- and case-insensitive. A result opens its page on its row, and Back returns to the results.
- **Motion:**
  - focus glint (once, 450 ms);
  - sliding focus (140 ms);
  - card tilt (±7°, 40 px lift);
  - staggered entrance (30 ms step);
  - all honour reduced motion.
- **BREAKING (behavior):** no stored setting changes key or value. Rows move, `ChoiceRow` cycling disappears from Settings, and the TV gear no longer opens its own panel.

## Capabilities

### New Capabilities
- `touch-input`: how pointer, touch, keyboard and D-pad highlight and focus interact on shared focusable rows.
- `settings-navigation`: structure, layout, navigation stack, back behaviour, choices, switches and reorderable lists of Settings.
- `settings-search`: the settings index, ranking, aliases and jumping to a row.

### Modified Capabilities
<!-- None: no existing spec covers Settings or input. -->

## Impact

- Code:
  - `app/src/main/kotlin/com/sokoul/pc/ui/Focus.kt` (touch fix);
  - `library/SettingsScreen.kt`, `SettingsSections.kt`, `LibraryAndSettings.kt`, `HomeRowsScreen.kt`, `AudioLanguagesScreen.kt`, `InterfaceLanguageScreen.kt`;
  - new `library/settings/` (model, index, components);
  - `live/TvSettingsPanel.kt`, `live/ProviderAccountPanel.kt`;
  - `App.kt` (wiring and sub-page flags);
  - `startup/onboarding/*` (cards reused);
  - `ui/Panels.kt`;
  - `theme/Theme.kt` (canvas, nacre, silver tokens);
  - `i18n/Strings.kt`.
- Platforms: Windows PC, Android TV, Android tablet.
- Tests:
  - new touch-input, settings model, search index and reorder tests;
  - existing settings render modes (`:app:renderScreens -PrenderMode=settings`).
- No backend change, no storage migration.
