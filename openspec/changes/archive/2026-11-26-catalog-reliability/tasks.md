## 1. Performance and recovery

- [x] Verify concurrent reads, interrupted refresh, and safe journal truncation with `ProviderCatalogTest` and `DesktopSyncTest`.
- [x] Install on Chromecast and verify the guide, channel drawer, directional zapping, and return focus. Available storage settled around 1.1 GB after start and refresh.

## 2. Source and catalogue reliability

- [x] Verify 4K metadata and discovery with `ReleaseNameTest` and `VersionsPanelTest`. Mickey 17 decoded at 3840 × 2080 on Windows.
- [x] Verify audio edition identity with Anime-Sama Kotlin and Node fixtures. Cowboy Bebop opened with a French track; two modern anime sources decoded with unlabelled audio tracks.
- [x] Verify dedicated results and episode identity with `GlobalSearchTest`, `SegmentedSeasonsTest`, `AutoNextTest`, and `TitleIdentityTest`. Retest the isolated carousel case with the semantic click action after the viewport fixture intercepted pointer input.
- [x] Record catalogue and playback observations in the CSVs in `build-output/catalogue-audit`. The inventory covers 23 works from 1962 through 2026.
