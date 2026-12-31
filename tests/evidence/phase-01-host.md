# Test run P1-HOST-20261231

Later changes and a newer APK are recorded in [the corrective run](phase-01-corrective.md). The results below describe the original build.

- Date/time/timezone: 2026-12-31, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Codex.
- Phase / test IDs: P1, host portions of T01/T02 and JVM fixtures relevant to T04/T06/T08.
- Commit/build type/version/config: base `1e896ba` plus Phase 1 working tree, debug `0.1-lab`.
- Test consent/authorization: owner authorized Phase 1 and deferred ADB/phone testing to a separate session.
- Environment: Linux x86_64, OpenJDK 21.0.13.1, SDK Platform 35 and Build Tools 35.0.0 in `~/Android/Sdk`, Gradle 8.11.1, ADB 37.0.0p1. Android Studio was not found on PATH or in the checked installation locations. The system Gradle failed to initialize native services, so the build used the project wrapper. The APK supports API 31 and up and targets API 35.
- Device aliases/model/OS/API: A/B/C confirmed Android 12 or later by owner. Exact models and API levels pending.
- Radio/mesh/permissions and power/lock states: not evaluated.
- Topology/distance: JVM loopback uses two simulated endpoints at ATT MTU 23.
- Payload bytes: 3-byte ASCII, 5-byte Unicode, 1024-byte binary; parser tests include 4096-byte maximum reassembly.
- Expected outcome: packaged debug APK, passing core unit tests and lint, no runtime Internet permission.
- Owner acceptance: Phase 1 pending.

## Host commands and outcomes

Build setup and results recorded independently of the phone test matrix. The
first wrapper-generation attempt in the restricted sandbox failed because
Gradle could not open its local daemon socket. Generating the wrapper with the
same local Gradle 8.11.1 distribution via authorized host execution passed.
The generated JAR matches the published SHA-256
`2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`.

The prior read-only workstation `adb devices` audit found zero devices. No
install, settings change, instrumentation, or further ADB work was performed.
The first combined build compiled and packaged the debug APK, then returned
exit 1 from lint's `SuspiciousIndentation` check. That callback code was
updated before the final check.

The final build used the Gradle wrapper with `ANDROID_HOME="$HOME/Android/Sdk"`,
`ANDROID_SDK_ROOT="$ANDROID_HOME"`, and an isolated `GRADLE_USER_HOME`.
All verification below ran locally without a connected device.

| Command | Outcome |
|---|---|
| `./gradlew --no-daemon :app:dependencies --configuration debugRuntimeClasspath` | PASS, exit 0. Pinned Android and Kotlin dependency graph resolved. |
| `./gradlew --no-daemon :mesh-core:test` | PASS, exit 0, initial 7 tests. |
| `./gradlew --no-daemon :app:assembleDebug :mesh-core:test :app:testDebugUnitTest :app:lintDebug` | PASS, exit 0, final 8 JVM tests with zero failures, errors or skips. The Android unit test task had no app-local test sources. Lint reported zero errors and two warnings for the pinned API 35 and Activity Compose 1.10.1. |
| `./gradlew --offline --no-daemon :app:assembleDebug :mesh-core:test :app:testDebugUnitTest :app:lintDebug` | PASS, exit 0. Fresh copy of the versioned and nonignored worktree files, with no project build outputs or local SDK settings. All 52 actionable tasks executed using the populated dependency cache. |
| `"$ANDROID_HOME/build-tools/35.0.0/aapt2" dump permissions app/build/outputs/apk/debug/app-debug.apk` | PASS, exit 0. Nearby Bluetooth, notifications, foreground service, and the app-scoped AndroidX receiver permission. No Internet or location permissions. |
| `"$ANDROID_HOME/build-tools/35.0.0/aapt2" dump badging app/build/outputs/apk/debug/app-debug.apk` | PASS, exit 0. Package `org.offlinemesh.chat`, minimum API 31, target API 35. |
| `"$ANDROID_HOME/build-tools/35.0.0/aapt2" dump xmltree app/build/outputs/apk/debug/app-debug.apk --file AndroidManifest.xml` | PASS, exit 0. The service is non-exported and has foreground-service type `connectedDevice`. |
| `"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose app/build/outputs/apk/debug/app-debug.apk` | PASS, exit 0. APK signature scheme v2 verified. |
| `python3 scripts/check_repository.py` and `git diff --check` | PASS, exit 0. |

Worktree debug APK SHA-256:
`689b3cf55fc3ec360df0d9f4818b8ca59d99393b357a5a1dcb57ed5bbdb7b2e6`.

No instrumentation ran because ADB/device actions were deferred. Source tests
exercise mutual HELLO, both directions at the default ATT MTU, wire validation,
duplicate chunks and fixtures, deferred link acceptance, partial timeout,
reconnection reset, and duplicate-link preference.

## Physical test matrix

| Test | Physical result | Evidence still needed |
|---|---|---|
| T01 | NOT RUN | Airplane mode, Bluetooth-only fixture exchange |
| T02 | NOT RUN | Debug APK installation on A/B/C |
| T03 | NOT RUN | Exact models and APIs, working scan/advertise and GATT roles on A/B/C |
| T04 | NOT RUN | 20 transfers each direction, actual byte validation and lab acceptance latency |
| T05 | NOT RUN | Denial, revoke, Bluetooth-off and explicit recovery |
| T06 | NOT RUN | Physical disconnects, reconnects, timeouts and resource cleanup |
| T07 | NOT RUN | 10–15 minute locked run, existing link and new discovery, both directions |
| T08 | NOT RUN | App and notification Stop, radio cleanup and no automatic restart |

Follow the [phone procedure](../../docs/FIELD_TEST_GUIDE.md#phase-1-phone-procedure).
JVM loopback evidence applies to source logic.
