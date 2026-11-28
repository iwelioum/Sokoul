## Context

On a Chromecast HD, a keypress during a VOD import reached a database read on the UI thread and exceeded Android's input deadline. The device later reached 2 MB of free storage with an approximately 960 MB write-ahead log. Independently, a title can have many versions from several providers, with confidence in the declared language and video size varying by release.

## Decisions

1. Serve cached provider reads from separate SQLite readers. Refresh populated Xtream channel catalogues atomically and keep one early publication for first import.
2. Serialize provider imports per database. Defer automatic bulk work on a nearly full device and make a best-effort checkpoint after imports and at Android startup.
3. Offer a 4K view across all candidate languages. Prefer precise file-level dimensions and keep hardware and language preferences in the playback ranking.
4. Treat VF catalogue editions independently of VOSTFR, and search across the dedicated series namespace with progressively published results.
5. Compare device and desktop behaviour with representative recent and older titles. Record declared attributes separately from actual decoded tracks and video size.
6. Treat the Xtream connection count as diagnostic metadata after a stream refusal. Keep the cooldown after a refusal, the delay after releasing our own stream, and the local recording guard.
