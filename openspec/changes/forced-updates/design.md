# Design

- D1 Cloud storage: Workers static assets, under `site/_updates/<app>/` (copied from `cloud/updates/`, not in git).
  `/_updates/*` is routed to the Worker first, which answers 404 to a direct request. The Worker reads the files
  through the `ASSETS` binding only after the session door. The file limit is 25 MiB; the APK is about 17 MB.
- D2 One file holds the signature line and then the manifest text (`manifest.signed`), the same layout as the home
  server's.
- D3 Required = `installedCode < minVersionCode` from a manifest whose signature verifies. Nobody can force a
  version, or skip one, without the update key.
- D4 The blocking screen takes every key: Back does not leave it. Its one button installs, or retries. When
  Android's permission is missing, the button opens that setting.
- D5 Silent install: `setRequireUserAction(USER_ACTION_NOT_REQUIRED)` on API 31+, and
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION` declared (API 33+). On API 34, `setRequestUpdateOwnership(true)`.
- D6 No server-side refusal of old clients. Versions before 1.1.0 send no version header, and a modified client
  could lie, so the signed manifest checked on the device is the control.
