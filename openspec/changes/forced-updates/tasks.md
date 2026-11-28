# Tasks
1. [x] core `minVersionCode`; server `sign-update --optional`; UpdatesTest.
2. [x] Cloud routes and assets; build-site copies `cloud/updates`; cloud test.
3. [x] App: required state, blocking screen, check every 6 h, clear 404 message; UpdaterTest.
4. [x] TV: silent install flags and permission.
5. [x] tools/release.ps1, UPDATE_STRATEGY.md.
6. [ ] Build 1.1.1, publish to the cloud, install on the devices, check on screen.

Checked 2026-11-27 on the Google TV Streamer (Android 14):
- 1.1.0 showed "Version 1.1.1 disponible" from the account cloud after `npm run deploy` (it was 404 before).
- Pressed: download, Android's confirmation once, `SokoulUpdate: installed`. Now 1.1.1 (10101), installer of record
  `com.sokoul.tv`, and Sokoul opened again by itself (splash).
- Still to see: the next required release (1.1.2) installing with no dialog, and the tablet (adb offline).

1.1.2 on the TV, 2026-11-27 12:05: the update screen appeared at launch, and Android installed with **no dialog**
(installer of record = Sokoul). Two faults:
- the screen offered "Réessayer" during the install. Now no button for 30 s while Android installs.
- Sokoul did not open again: Android 14 refused the start from MY_PACKAGE_REPLACED ("Background activity launch
  blocked"). Now the session's status is an activity PendingIntent sent by the system, with the creator's
  background start allowed (API 34); MainActivity shows a confirmation request that comes that way.
  To check with 1.1.3 → 1.1.4.


1.1.3 → 1.1.4 on the TV, 2026-11-27 12:18: installed with no dialog, but Android 14 still blocked the start
("Background activity launch blocked", twice), even through the installer's activity PendingIntent. Its exemption
is "display over other apps": 1.1.5 asks for it on the first screen (recommended). Checked: the screen lists it
and its button opens Android's page. To check once the owner turned on the Sokoul line: 1.1.5 → 1.1.6 reopens.

1.1.5 → 1.1.6 on the TV, 2026-11-27 12:32, with "display over other apps" granted: required update installed
with no dialog, Android's status opened MainActivity, Sokoul was back on its home screen in under a second
(no "Background activity launch blocked"). Forced updates: done.
