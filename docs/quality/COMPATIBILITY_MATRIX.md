# Compatibility matrix

2026-11-26. **Checked** = seen working on a real device on that date. **Code** = what the code does, not tried.
**Earlier** = used by the owner before this date, not re-checked. **Not tested** = nobody tried. **No** = does not work by design.

| | PC app | Web on the PC | Web remote (phone) | Google TV Streamer | Tablet (Tab S7 FE) | Formuler | iPhone (web) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Sign-in to the account | code | checked | checked (Access + session) | not tested (server loopback-only) | not tested | not tested | not tested |
| Catalogue | earlier | checked | checked | checked 26/11 (app's own keys) | checked 26/11 (own keys) | not tested | not tested |
| Video | earlier | code | **no** (S10) | earlier (legacy backend) | not tested | not tested | no remote; home after `lan` — not tested |
| Live TV / EPG | earlier | code | no (video) | earlier | not tested | not tested | not tested |
| Subtitles | earlier | code | no (video) | code | not tested | not tested | not tested |
| Source policy | code (signed in only) | checked | checked | code (build of 26/11 installed) | not tested | not tested | — |
| Key loans | no (device keys) | code | code | no (device keys) | no | no | code |

## What blocks the empty cells

- Server listens on 127.0.0.1 only: no device at home can sign in until `lan` is on
  (`docs/infrastructure/NETWORK_ARCHITECTURE.md`).
- The TV (Ethernet, 192.168.0.21) runs the 26/11 build. It first crashed at start on an Uqload regex that
  Android's ICU rejects (an unescaped `}`); fixed in `Uqload.kt` and reinstalled, home screen checked.
- The tablet runs the 26/11 build (installed over USB), home screen checked. Over Wi-Fi it cannot reach the server
  PC: the tablet and the PC (both on the home router Wi-Fi) do not see each other, while both reach the wired TV. Until
  that is fixed (home router Wi-Fi isolation, or the PC on Ethernet), the tablet cannot use the account at home.
- The TV reaches the legacy ports through `SokoulLegacyLanOnly`: checked 2026-11-26.
- No member account exists yet, so nothing has been seen from a member's side.
- Formuler and iPhone: no device on hand during this phase.
