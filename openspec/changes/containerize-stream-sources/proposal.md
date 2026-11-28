## Why

The Ktor server already resolves French Stream, PurStream and Anime-Sama through shared Kotlin adapters. Run that server and its web client directly as a Sokoul host service so source lookups and playback do not depend on Docker or the Node/Python backend.

## What Changes

- Use the Gradle JVM distribution and the existing Windows service installer.
- Keep Ktor bound to loopback, keep the vault key outside the data folder, and disable the legacy sports upstream in the native server configuration.
- Use the server's public-internet HTTP transport and system DNS for its catalogue lookups.
- Track provider migration and production cutover as pending until each remaining dependency has an approved, working replacement.
