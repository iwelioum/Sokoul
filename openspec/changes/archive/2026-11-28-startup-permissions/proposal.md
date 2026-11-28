# Permissions first, then the intro and the setup

## Why
The owner wants a freshly installed app to ask for everything it needs at once, before anything else: then the
Sokoul animation, then the setup. Today the two Android permissions that need the person arrive by surprise:
- "install apps" in the middle of a forced update;
- "exact alarms" from the recordings screen.

## What changes
- First launch order: Autorisations → animation Sokoul → configuration (or profiles, or home).
- One screen lists only the permissions this device needs and does not have yet, each with one line saying why.
  - **Installer les mises à jour** (`REQUEST_INSTALL_PACKAGES`): required, because updates are forced.
  - **Enregistrer à l'heure exacte** (`SCHEDULE_EXACT_ALARM`, Android 12+): recommended; "Plus tard" skips it.
- Each row's button opens Android's own page for that permission. Back on Sokoul, the row turns to "Autorisé" by
  itself. "Continuer" is available once the required ones are granted.
- The screen comes back at launch only if a required permission is withdrawn. A skipped optional one is not asked
  again at launch; the recordings screen still asks when needed.
- The PC has none: no screen.
