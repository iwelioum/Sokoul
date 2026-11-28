# Tasks

## 1. Tablet scale
- [x] 1.1 Upright density at the root (`ScaledRoot`). Check: tablet screenshots of Home, TV, Sport — bar and text at tablet size.
- [x] 1.2 Bar always on screen on a tablet; bottom tabs upright. Check: tablet screenshot, labels readable. (Bottom tabs: Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.)
- [x] 1.3 Gesture inset under the bottom tabs. Check: tablet screenshot, labels not cut. (Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.)

## 2. Live TV
- [x] 2.1 Controls by view; More menu; Sport out of the row. Check: tablet portrait + PC screenshots, nothing off-screen.
- [x] 2.2 Immersive preview on top; group chips upright. Check: tablet portrait screenshot with the owner's channels.
- [x] 2.3 Channel rows readable (title on its own line, progress under text). Check: screenshot, no title cut below 24 characters.

## 3. Sport
- [x] 3.1 EPG matching of a match to the owner's channels (`SportGuideMatch`, unit tests on normalisation and window). Check: test class + tablet "Where to watch".
- [ ] 3.2 Match page (key events, line-ups, stats, table, form) from ESPN summary. Check: parser test on a saved answer + screenshot.
- [x] 3.3 "On your channels now": live sports programmes from the guide. Check: screenshot.

## Checked on the Galaxy Tab S7 FE, 2026-11-23
- Upright: Home, TV (Direct and Guide) and Sport at tablet size, bottom tabs readable above the gesture bar.
- Sideways: bar always visible; TV Direct with TF1 live large; Sport hero; Brentford–Everton found on beIN SPORTS 1 English and 2 from the owner's guide (20:30–00:30).
- Not done: 3.2 match page; tablet held upright not re-checked after the last Sport change (device was turned sideways).
