## Native deployment

Build the JVM distribution with the existing Gradle wrapper and install it with `tools/install-server.ps1`. Run it using the existing Windows scheduled task and service helper. Keep the Ktor listener on loopback and the vault key outside the data folder. The native installer preserves the existing server database and key paths.

## Sources

`DefaultSources` already supplies FStream, PurStream and Anime-Sama. Pass the guarded HTTP client's DNS to the shared adapters on the server. Extend the Anime-Sama constructor with the same DNS injection already used by FStream and Coflix. The standalone applications retain their existing DNS behavior.

Set `sports.legacyEnabled=false` in the native server configuration. Ktor can still serve the existing ESPN scores route. The sports endpoints that used the legacy adapter report an unavailable upstream without contacting it. Existing installations retain their legacy sports configuration by default.

## Outstanding Providers

- Wiflix and Cpasmal have native direct-request adapters with mocked tests. Live playback and production installation remain unverified.
- J1F has a native direct-request adapter. It does not use the legacy CycleTLS/proxy path; if ordinary requests are refused, it reports unavailable. Live playback remains unverified.
- Omega has a native FrenchCloud adapter. Its live playback and production installation remain unverified.
- SwiftFlow has a native adapter using its configured base URL and per-install API key. The owner must configure those values; live playback remains unverified.
- KissKH remains unported: its legacy metadata path requires SOCKS proxy transport. Do not port proxying that evades provider access controls; an authorized direct API is needed.
- Streamed's published site announces its closure. Its legacy player uses a separate protected resolution flow.

Keep the current instance and clients in place until their replacement routes have been tested and the owner approves the cutover.
