## Runtime path

`DefaultSources` constructs `KissKH` with the existing guarded `OkHttpClient` and the caller's per-user TMDB lookup. The adapter searches the first-party KissKH HTTPS endpoints, matches the requested title and episode, asks the provider's episode endpoint, validates the returned public HTTPS media URL, and returns a Sokoul `SourceLink`.

The episode request uses the current provider bundle only when its SHA-256 matches a checked-in approved algorithm record. Do not evaluate downloaded JavaScript. A changed bundle or module hash returns `unavailable` until the provider integration is reviewed and updated.

## Network and failure policy

- Direct HTTPS only, fixed KissKH host, guarded public DNS and socket checks.
- No SOCKS proxy, proxy rotation, browser impersonation, or fallback transport.
- Bound response size, request time, and concurrent calls; propagate coroutine cancellation.
- 403, 429, challenge pages, missing bundle approval, and malformed media URLs return `unavailable`.
- Never log signed player URLs, request keys, or subtitle payloads.

## Sport source

Streamed's official host now serves its closure notice and redirects its old documentation there. Do not port the protected legacy Streamed resolver or point to its suggested third-party sites. Keep ESPN event metadata and the user's own IPTV service as the available sports paths until the owner selects an active provider with an authorized interface.

## Verification

MockWebServer tests cover title search, film and series episode selection, approved bundle validation, direct media links, malformed/oversized responses, and provider refusal. Then run the complete `sources` and `server` test suites and produce the native Gradle distribution. Live playback remains a separate acceptance check.
