# Premium unified design

## Why
The owner rejected the merged Figma model of 2026-11-21: coloured chrome (icon tiles, channel tiles, team colours, blue
switches), type below the PRODUCT.md floors, screens copied from older boards with three different navigation bars, and no
states or transitions to code from. Sokoul's binding direction is Apple TV / tvOS; the interface must be monochrome, lead
with artwork and read as one product on TV, tablet and PC.

## What Changes
- DESIGN.md becomes the visual authority (world, grid, tokens, type scale, icons, components, motion).
- A monochrome component set replaces the coloured one in Figma and later in `theme/Theme.kt` and `ui/*`.
- Every main surface gets a full specification with states: navigation shell, Home, title page, player, live TV (guide and
  sport), search, settings, profile choice.
- Tablet portrait is drawn at the landscape scale with sections in a bottom bar (ScaledRoot scales by the short side).
- Settings drop coloured category tiles and switches for tvOS rows with text values ("Activé" / "Désactivé").

## Impact
- Figma file "Sokoul — Réglages": pages "Sokoul · Système" and "Sokoul · Écrans" rebuilt; older pages stay as archives.
- Code to follow (separate tasks): `theme/Theme.kt`, `ui/Panels.kt`, `ui/Cards.kt`, `shell/NavShell.kt`, `ui/ScaledRoot.kt`,
  `home/HomeScreen.kt`, `title/*`, `playback/ui/*`, `live/*`, `search/*`, `library/Settings*`, `startup/ProfilesScreen.kt`.
- Supersedes the visual parts of `settings-redesign` (graphite + nacre canvas); its navigation and touch requirements stay.
