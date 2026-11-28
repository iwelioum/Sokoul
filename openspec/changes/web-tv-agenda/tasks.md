- [x] Account cloud schedule: `cloud/src/football.ts`, route behind the session door, unit tests in `cloud/test/football.test.ts`.
- [x] Sports page on the account website shows the schedule only (streams and channels stay home-only); results
      hidden until "Afficher les scores", remembered per profile in the browser. Checked 2026-11-28 in headless
      Chrome on `MOCK_CLOUD=1 node web/dev/mock-server.mjs`, at 1280 and 390 px: hidden, shown after the click,
      kept after a reload, no console error.
- [ ] Verify account isolation and signed release delivery.
