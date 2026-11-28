# Proposal

## Why

The owner wants the web client (iPhone, iMacs) to look exactly like his PC/TV apps: "la même DA de mes applications sur
le site, car il y a beaucoup qui diffère". Today the web client is a lookalike: different sizes, spacing, cards, nav,
title page and player chrome. He also asked for improvements while porting, and for every row to carry one title only.

## What Changes

- Each web screen is ported from the app's own code and renders (theme/Theme.kt tokens and Type scale, ui/Cards.kt
  cards and rows, shell/NavShell.kt bar, title/*, playback/ui/*), not re-imagined: same structure, proportions, focus /
  hover states, motion timings (DESIGN.md §7).
- Side-by-side checks: an app render (`:app:renderScreens`) next to a web screenshot of the same screen with the same
  real data, at TV/desktop and phone sizes; differences fixed on the web side, or noted when the app itself is wrong.
- Robustness: empty data, missing artwork, long titles, slow or failing server answers, offline (break-ui), iPhone safe
  areas and standalone mode (mobile-native).
- Rows: one heading per row (done in 403d7fa), varied rows from the same plan as the apps.

## Out of scope

- New features the apps do not have.
