# Forced updates from the account cloud

## Why
- The devices are linked to the account cloud (account.sokoul.example), but updates were only served by the home
  server. The TV asked the cloud, got 404, and showed "the home server did not answer". No update could ever arrive.
- The owner wants every device that connects to run the version they publish, as streaming services do: no choice
  to stay on an old version.

## What changes
- The account cloud serves the signed manifest and the APK (`GET /api/updates/<app>`, `/file`), behind the session,
  from files deployed with the Worker. The home server keeps the same routes.
- The manifest gains `minVersionCode`, inside the signature. `sign-update` sets it to the version itself, which makes
  every release required, unless `--optional` is passed.
- On the TV and the tablet, a required version blocks the app on one screen, "Mise à jour obligatoire". The app
  downloads it at once and hands it to Android. It checks at launch and every 6 hours.
- From the second update on, Android 12+ installs without asking (`USER_ACTION_NOT_REQUIRED`, the app is its own
  installer of record). The first update, and allowing Sokoul to install apps, still need one confirmation on the
  device. Android allows no way around that for an app outside the Play Store.
- A 404 from a server without updates reads "this server does not offer updates yet", not "did not answer".
- `tools/release.ps1`: build, sign, copy to the cloud, then deploy.

## Not changed
- The PC app (the owner's own builds) only announces a version. Builds without keys never check.
