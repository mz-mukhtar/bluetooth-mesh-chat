# Test run SPRINT06-HOST

- Date: 2027-01-02. Agent: Claude Code (implementer).
- Phase / tests: 0.6.0-alpha sprint, Milestones A–F; host portions of T48–T54, T56–T58, T60–T63, T65–T67 and the earlier host suite.
- Commit/build: `ac0c3ca` on `sprint-0.6`, debug, `0.6.0-alpha` (code 7).
- Consent: not needed (synthetic data). Environment: JVM and Robolectric (SDK 35). No phone or emulator; `adb devices -l` listed none.
- Commands: in a fresh clone, `./gradlew :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --offline --no-build-cache` with `ANDROID_HOME=$HOME/Android/Sdk`; `python3 scripts/check_repository.py`.
- Results: PASS. 178 tests, 0 failures, 0 skipped. Lint 0 errors; 2 warnings in the fresh clone and 7 in the working tree (the other 5 report newer dependency versions).
- APK: `app/build/outputs/apk/debug/app-debug.apk`, 31,754,721 bytes, SHA-256 `27b13ad8838bc3dc0a201f96490a6ca47ccb3da2fe37786d81271069a522c365`. The fresh clone and a clean rebuild of the working tree gave the same hash; an incremental build did not.
- Signature: v2, certificate SHA-256 `55c4af95ff1e9b58337fd700e1c28b7d50f19aae854e9a7cce22bc576a78453e`, the same as 0.5.0-alpha.
- Manifest: no Internet, location or network-state permission; same permissions as before. One change, `launchMode="singleTop"`. Backup rules unchanged.
- Dependencies: no change from `185ffcf`; only the version lines changed in the build files.
- Limitations: screens, notifications on a device, Bluetooth transport of the new frames, upgrade of an installed app and all three-phone tests (T55, T59, T64, T68) are NOT RUN. No screenshots. No independent review. A host migration test uses a database written by the 0.5.0 classes, not an installed app.
- Owner acceptance: pending.
