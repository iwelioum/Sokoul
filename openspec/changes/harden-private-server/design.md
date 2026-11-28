# Design

## D1 — One guard at the socket

`onlyPublicInternet()` (`server/.../LiveTv.kt`) keeps its DNS filter and adds a network interceptor
(`PublicSocketOnly`) that checks `chain.connection().route().socketAddress` with `StreamRelay.isPublicAddress`, the
same rule the relay already applied. Network interceptors survive `newBuilder()`, so a service that replaces the DNS
(the sites use a DNS-over-HTTPS fallback) keeps the guard. Clients covered: IPTV/Xtream, key checks, subtitles, the
relay, and now the streaming sites (`Services.sourceFactory` default). Not covered on purpose: TMDB (fixed base URL),
the sports client (talks to the local backend on loopback). ffmpeg reads an address that already passed `publicName`;
its own redirects stay unchecked (noted in the threat model).

## D2 — Remote video off by default

Decided by the owner on 2026-11-26 (plan approval). Detection: any Cloudflare header on the request
(`AccessGate.fromCloudflare`); the network lock has already validated the Access assertion by then, so the header
cannot be forged from outside. Paths: `^/api/(stream/.*|play/start|live/start|live/replay/start|live/vod/[^/]+/start|sports/events/[^/]+/start)$`.
Browsing, search, lists and sync stay available remotely. `remote.video=true` restores the relay for an owner who
accepts the risk (or later moves to a paid product).

Consequence the owner must know: with `lan=false`, a phone at home that opens `sokoul.example` also goes through
Cloudflare and is refused video. Local playback paths (LAN access, direct playback in the apps) are Phase 4.

## D3 — Key location by script, not by a new default

Changing the built-in default would break existing installs (the server refuses to start when the key is missing
but the database holds keys). The script copies, verifies byte for byte, restricts the ACL, writes `vault.keyFile`,
and leaves the old file for the owner to delete after a successful restart.
