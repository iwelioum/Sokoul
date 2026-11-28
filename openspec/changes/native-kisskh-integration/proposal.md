## Why

The owner states that this Sokoul integration is commissioned by KissKH. Its current resolver still lives in the legacy backend, so KissKH playback depends on that backend instead of the native Ktor source runtime.

## What Changes

- Add a native KissKH source for film and episode lookups.
- Use direct HTTPS requests to KissKH from the guarded server HTTP client. Do not use SOCKS proxies, proxy rotation, or browser impersonation.
- Reproduce the provider's current first-party episode request format with a pinned, verified bundle algorithm. Refuse playback if the provider changes that format until the integration is reviewed.
- Keep the provider owner-only and report ordinary HTTP refusals as unavailable.
- Keep Streamed unavailable: its official site announces closure. A live sports replacement needs an active, owner-approved provider.

## Impact

This moves KissKH metadata and episode lookups into `sources/` and removes its native server dependency on the legacy KissKH route. It sends TMDB title names and episode identifiers to KissKH. It does not alter Streamed or choose another sports provider.
