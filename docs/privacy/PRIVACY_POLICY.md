# Privacy notice (for the people invited to Sokoul)

Sokoul is a private service run by one person, the owner, on their own PC, for family and friends. It is not a
company and sells nothing. This notice says, in plain words, what happens to your data. The detailed table is in
`DATA_INVENTORY.md`.

**What the owner's server keeps about you**
- Your name in Sokoul and your passphrase, as a hash. Nobody can read the passphrase back, not even the owner.
- Your signed-in devices: their names, when they were last used, and the Sokoul version they run.
- Your profiles, where you stopped in each video, and your list. These are used only to sync your own devices.
- The keys you add for your own services (Real-Debrid, IPTV, subtitles). They are stored encrypted, and are used
  only to make requests on your behalf. They are never shown in full, not even to the owner.

**What the owner can see**
- That your account exists, its role, its number of devices, the app versions in use, and when it was last active.
- The owner **cannot** see what you watch or where you are.

**What leaves the server**
- Searches and title ids go to the catalogue services (TMDB, AniList, MangaDex).
- Your own keys go to their own services when you use them.
- Remote access goes through Cloudflare, which checks your e-mail with a one-time code and keeps its own logs.

**How long**
- Until you delete it, or the owner removes your account.
- Encrypted backups of the server are kept 14 days.
- A removed account is deleted from the server at once, together with its sessions and keys.

**Your choices**
- Réglages › Compte: sign out a device, or every device.
- Réglages › Sources: remove a key.
- Réglages › Outils: clear a profile's history on a device.
- Ask the owner to remove your account.

Questions go to the owner directly.
