# Proposal

## Why

The owner wants Sokoul on his iPhone 16 Pro Max and on his two iMacs (being reinstalled with macOS), with updates
distributed from one place, at no cost and strictly private. A native iOS app needs a Mac, Xcode and either a paid
developer account or a re-sign every 7 days, and App Review would refuse a scraping/IPTV aggregator (audit §4). A web
app served by the owner's own Sokoul server, behind Cloudflare Tunnel + Access (sokoul-server lot 3), reaches every
device with a browser, is updated by updating the server, and costs nothing.

## What Changes

- A web client in `web/` (static files, no build server needed at run time) served by the Sokoul server at `/`, behind
  the same two locks (network: Cloudflare Access or LAN; application: Sokoul session).
- Installable on the iPhone home screen (manifest, icons, standalone display, safe areas) and usable in Safari on macOS.
- Screens, in this order: sign-in (and the `/link` confirmation folded in), profile choice, home rows from TMDB through
  the server, title page, search, player, Sources et clés (the same ServiceGuides content, read from the server), account.
- Playback: the server resolves sources with the `sources` module and relays the stream; MKV and audio Safari cannot
  play (AC3/E-AC3/DTS) are remuxed to HLS by ffmpeg on the server (sokoul-server task 8.2).
- Look: the Apple TV monochrome design of DESIGN.md, adapted to touch and pointer (tvOS rules for focus become hover
  and press states).

## Out of scope

- Public sign-up, any store distribution, offline downloads.

## Impact

- New `web/`; server routes to serve it and the JSON endpoints it needs (catalogue proxy without exposing the TMDB key,
  sources, stream relay); docs/server.md.
