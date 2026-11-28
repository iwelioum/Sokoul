# KissKH in the Sokoul player, through its developer's framed player

## Why

KissKH was legacy-only (blocked 2026-11-25). Its developer publishes a player for KissKH episodes,
`https://2ivdeo.buzz/kisskh/<episode id>`, that opens only inside an iframe, and the owner has the developer's
permission to embed it (2026-11-27). The owner asked for it inside Sokoul's own player.

## What changes

- `sources`: a new link format, `Frame`: a page shown as is by the web client, never fetched by Sokoul. KissKH keeps
  its catalogue search (search, then the drama's episodes) and its signed episode request (`kkey`, checked against
  the site's bundle hash), which gives a direct HLS/MP4 version for every client; the player address is added as a
  second, web-only version.
- Server: KissKH joins the default sources (owner only by default, like every unverified site); a framed version
  ranks after the others and starts as `{ type: "frame", url }` with nothing relayed; `frame-src` allows the player.
- Web player: a framed version fills the stage in a sandboxed iframe; the way back and the versions stay at the top;
  the player's `postMessage` events save the resume point, go to the next episode and fall back to the next version.
- Apps (PC, Android): framed links are left out; their native players need the media itself.

## Not in this change

- A WebView player on Android TV or tablet.
- Reading the player page from the server, or imitating an iframe to get the media address.
