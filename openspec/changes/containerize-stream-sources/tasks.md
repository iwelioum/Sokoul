## 1. Native server and independent source runtime

- [x] Build the JVM distribution and run the `server` and `sources` test suites. `gradlew.bat :server:test :sources:test :server:installDist --console=plain` passed (164 server tests and 64 source tests).
- [x] Smoke-test the isolated Linux image and confirm health, web assets, owner setup, the source registry and disabled legacy sports. The instance was stopped.
- [ ] Install and smoke-test the native server through the existing Windows service helper.
- [ ] Update the server runbook, provider inventory and threat model for native installation.

## 2. Provider acceptance and cutover

- [ ] Verify French Stream, PurStream and Anime-Sama playback using authorized content through the container.
- [ ] Verify host and LAN boundaries on the deployment host.
- [ ] Confirm approved upstream interfaces and verify Wiflix, Cpasmal, J1F, Omega, SwiftFlow and KissKH playback.
- [ ] Confirm a replacement for Streamed and verify events and playback.
- [ ] Verify the clients that still use the legacy stack and obtain owner approval before shutting it down.
