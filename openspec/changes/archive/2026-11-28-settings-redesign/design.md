# Design

Source of truth: `docs/design/Sokoul-refonte-reglages.md` (owner brief) and the Figma file "Sokoul — Réglages" (`FIGMA-FILE-KEY`).
- Pages 01–06 are the screens.
- "Composants" holds the parts.
- "07 · Mouvements" holds the motion.

## D1. Touch never hovers

`tvFocusable` keeps one highlight model, `focused || hovered`, but only a mouse or stylus can hover:
- `Enter`/`Move` return early when any change is `PointerType.Touch`;
- `seen[0]` is cleared on `Release`, on cancel and when focus leaves;
- a touch tap still requests focus and clicks, but never sets `FocusSource.lastWasMouse`.

**Why:** the stuck highlight comes from `Move` on touch with no matching `Exit` (Focus.kt l.113-129). A press shows only through the component's own pressed state.

## D2. One navigation model

`SettingsModel` holds:
- `families → categories → pages`;
- a stack of `Destination(pageId, subPageId?)`;
- the last focused row id per page.

Rows are declared once as data, with id, labels FR/EN, aliases, kind (page, choice, switch, info, reorder), getter/setter and visibility. Screens and the search index both read these definitions.

**Why:** search and focus restoration need stable ids, and today each pane hand-writes its rows.

## D3. Layout by window, not by platform

- Two panes when the window is wide enough for labels and values at the reference size (TV, PC, tablet landscape).
- One column with a pushed page otherwise (tablet portrait).

The tablet frame reuses the onboarding density (`startup/onboarding/OnboardingScreen.kt`: short side = 1200 dp). TV and PC keep `ScaledRoot`.

## D4. Choices open a list

- A choice row shows its value; OK, click or tap opens a `GlassMenu` anchored to the row, with focus on the saved value.
- OK applies one change and closes. Back closes without change and restores the row's focus.
- On tablet portrait, a bottom sheet is used when the list does not fit near its anchor.

`ChoiceRow` cycling is removed from Settings, with two exceptions:
- on/off values become a switch flipped by a press;
- other two-value settings swap in place, because a two-line list adds a step for nothing.

## D5. Scope stays where it is stored

Rows are shown under the family that matches their real storage scope. A row the brief places under "profile" but stored per device keeps its storage and states its scope in its description. Each such case is recorded here when found.

## D6. Content sources reuse onboarding

The cards, states and sheets of `OnboardingModel`/`OnboardingScreen` are reused in the panel. "Live TV" and the "TV channels" card open the same subscription screen. The TV gear opens Settings › Live TV and Back returns to the TV page.

## D7. Search index

- Entries: `(pageId, rowId, labelFr, labelEn, aliases, pathFr, pathEn)`.
- Matching normalises case and accents.
- Ranking: exact label, then label prefix, then label word, then alias.
- Hidden or unavailable rows are not indexed.

Opening a result:
1. push the page;
2. bring the row into view;
3. give it focus (D-pad) or a 1.2 s silver marker (touch).

Back returns to the results with the same query, scroll position and focused result.

## D8. Motion

| Motion | Spec |
|---|---|
| Glint | One silver sweep, 450 ms, ease-in-out, after the 120 ms nacre fill |
| Sliding focus | 140 ms ease-out, D-pad only |
| Card tilt | ±7° toward the D-pad direction, 40 px lift, 1200 dp perspective, TV and PC only (no tilt on touch) |
| Stagger | Rows 30 ms apart, 10 px rise, 240 ms; menu 160 ms scale 0.96→1 from its anchor |

All are disabled under reduced motion (animator scale 0 / OS setting).

On Formuler-class TVs the effects are measured with `tools/tv-perf.mjs`. If a frame budget is exceeded, the glint is dropped first and blur is never used.

## D9. Tokens

Added to `theme/Theme.kt` from the Figma variables:
- `Palette.Canvas #090909`;
- `Palette.FocusFill #F8F5ED` and `FocusFillEnd #E4E0D6` (nacre);
- `Glass.Silver` and `Glass.Dense`.

The existing `Glass`, `Corners` and `PanelType` stay.
