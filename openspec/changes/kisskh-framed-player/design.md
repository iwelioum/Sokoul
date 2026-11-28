# Design

## Flow

1. `KissKH.find`: TMDB titles → `/api/DramaList/Search` (one title at a time, stopping at the first that matches or at
   a refusal) → `/api/DramaList/Drama/<id>` → episode id → `SourceLink(format = Frame, url = <player>/kisskh/<id>)`.
2. `Playback.start`: a `Frame` link returns `StartBody(url, "frame")` without the relay. The URL is built from a fixed
   HTTPS origin and a number.
3. `player.js`: `type === "frame"` → `showFrame`: checks the origin is `https://2ivdeo.buzz`, adds `autoplay=true`,
   frames it with `sandbox="allow-scripts allow-same-origin allow-presentation"` and `referrerpolicy="origin"`
   (the document itself sends no referrer).

## Player events

Read only from the iframe's window and origin. `time` / `watching-log`: position and duration (saved every 15 s and
on the way out); `complete`: resume point at the end, then the next episode when "autoplay next" is on; `error`:
the next version before the first position arrives, the error message after.

## Limits

- The player cannot be told where to start: a framed version always opens at the beginning.
- Sokoul's subtitles, audio tracks and controls do not apply; the player brings its own.
- If the developer's permission is tied to a domain, playback from a LAN address may be refused by the player.
