# Design

## Decisions

1. **Upright scale at the root.** `ScaledRoot` picks `uprightDensity` when `Form.tabletPortrait`. Pages that already wrapped themselves in it compute the same density, so nothing doubles.
2. **A tablet's bar never hides.** `immersive` excludes `Form.tablet`; upright, `BottomTabs` (112 dp, 34 dp icons, 21 sp labels; Superseded 2026-11-25: the bottom bar was removed on purpose; all navigation is in the top menu behind the avatar/icon on every form factor.) The activity pads the navigation-bar inset (Android 15 draws edge to edge); the inset is zero on a TV and while a video hides the system bars.
3. **TV controls follow the view.** Direct needs group, view and search; Guide adds Now / Tonight / Tomorrow. Rarely used actions go behind one "More" button. Sport is reached by its tab only.
4. **Where to watch = the owner's guide first.** For a match, search programmes of the active playlist overlapping [start − 30 min, start + 3 h] whose normalised title holds a significant word of each club (accents, case, "FC", "AS"… set aside). Matching channels are ranked by how much of the window they cover. Teamarr's limit holds: a generic title ("Football") cannot be matched; those channels are not shown as certain.
5. **Match page from one summary call**, cached a minute while live and an hour otherwise.

## Rejected

- Guessing broadcasters per league as the main answer: it was wrong per match and named channels the owner may not have.
- A TV control row identical on TV and tablet: upright it ran off the screen.
