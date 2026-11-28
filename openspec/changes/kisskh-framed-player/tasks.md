# Tasks

1. [x] `LinkFormat.Frame`; KissKH returns the direct media (kkey) then the player address. `KissKHTest` 5/5.
2. [x] Server: KissKH in `DefaultSources` and the provider registry (owner only); frame start; ranking; CSP.
       `PlaybackTest` 15/15 including the framed version and the CSP.
3. [x] Web player: sandboxed frame, top controls, postMessage progress, next episode and fallback.
4. [x] Apps skip framed links (`WebSources.webLink`); `:app:compileKotlin` passes.
5. [x] Docs: API inventory, provider compliance (developer's permission), threat model.
6. [ ] Live check in Chrome on `sokoul.example` after the server update: a KissKH episode plays in the frame,
       the resume point and the next episode follow the player's events.
7. [ ] Independent `judge` review.
