# Design — premium unified design

Authority: `DESIGN.md` at the repository root. This file records the decisions and their reasons.

## D1 Monochrome chrome
Colour only from artwork and the live state. Reason: Apple TV keeps the frame neutral so that every poster reads; the owner
was shocked by coloured tiles. Consequences: icons are white glyphs, never in tiles; channel logos sit on neutral plates;
match cards use a still or the competition art, not team colours; switches become text values.

## D2 Type floors
Body 29, secondary 25, titles 48 on the 1920 frame (PRODUCT.md). Everything smaller in the previous model is raised;
captions become Secondaire 25.

## D3 One shell
One navigation bar component (glass pill) in landscape, one bottom bar in portrait; every screen uses them.
(Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.) Settings and
search use the same bar with no active section.

## D4 Focus is light
Focused element: fill `#F5F5F7`, ink `#0B0B0C`, lift (1.02 rows, 1.06 cards, 1.08 posters/buttons, 1.1 round buttons),
shadow y 18 blur 40 at 50 %. A specular glint (white 0 → 18 % → 0 diagonal) crosses a focused poster once in 600 ms.

## D5 Glass only for overlays
Panels, the nav pill, menus, toasts. Never page backgrounds, never cards.

## D6 Portrait scale
Tablet portrait frame 1200 × 1920 at the landscape density. `ScaledRoot` computes its factor from the short side.

## D7 Settings, tvOS style
Landscape: left half holds the category's large monochrome glyph (160) and title; right half lists the rows. Portrait: the
profile header (avatar 200) then the categories as rows with a 34 glyph, each pushing its page. Toggles show "Activé" /
"Désactivé" and switch on press.

## D8 Motion
Kept from the app (Panels 220 ms, focus 140 ms, springs for cards). Added: hero cross-fade 300 ms between pages, title rise
24 dp, glint on focused posters, skeleton shimmer 1.4 s.
