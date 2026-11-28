## Why

Viewers need to distinguish a title match, a playable version, and a verified video or audio track. The Chromecast also needs to keep serving the live catalogue while provider writes are in progress. A full disk and overlapping refreshes can make a working catalogue look unavailable.

## What changes

- Keep cached channel and programme reads independent of the writer, reduce repeated Xtream writes, and reclaim oversized SQLite journals.
- Make available 4K candidates discoverable across language preferences without changing automatic playback preference ordering.
- Treat explicit audio editions and subtitle labels separately and keep dedicated series and episode discovery stable.
- Validate representative titles across release periods and record catalogue, source, and playback outcomes separately.

## Capabilities

### New capabilities

- `catalog-reliability`: Responsive cached catalogue, precise version metadata, and predictable title and episode discovery.

### Modified capabilities

None.

## Impact

Shared Kotlin catalogue, source matching, title search, and Android TV startup. Mainapi anime metadata parsing has matching fixtures.
