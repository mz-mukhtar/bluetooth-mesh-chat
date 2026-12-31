# Phase 5 host checkpoint

- Date and operator — 2027-01-01, Codex. Local branch `phase-4-5-reliability-ux`, Phase 4 base `fcd7d93`.
- Authorization — combined implementation sprint. No device, ADB, installation, personal messages or external distribution. Physical and owner gates for Phases 1–5 pending.
- Environment — Linux, JDK 21, Gradle 8.11.1, AGP 8.7.2, SDK and Build Tools 35.0.0, Robolectric API 35 SQLite. Debug build `0.4-5-prototype`, version code 4.
- Scope — R09, R10, R11 and R17, host portions of T34–T38. Chats, Contacts, Settings and Diagnostics read the protected journal and persistent pins. The real secure service accepts the fixed synthetic fixture only. Database v1→v2 adds encrypted 256-entry archive, preserving queue and replay state. Clear history strips local plaintext fields and archive without removing identity or routing records.
- Command — `env GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
- Result — PASS, 55 tasks, 103 JVM tests, no failures or skips, lint 0 errors and 6 version warnings, debug APK built. Baseline 98 tests preserved. New checks cover service policy, encrypted names after restart, SQLite v1 migration, archive after expiry, confirmed history clearing and message labels.
- Independent review — [six source findings](phase-45-independent-review.md), including three high priority persistence and offline-management defects, corrected after this checkpoint. The final integrated evidence records the rerun and artifact checks.
- Limits — Compose navigation, camera scans, large font, rotation, accessibility, screen-off BLE, backup behavior and Android Keystore require physical validation. The UI can show local drafts but the service blocks nonfixture content. The 256-entry archive evicts older local history. The four existing verified pin slots remain a prototype capacity limit.
- Physical evidence — NOT RUN. Follow the [consolidated acceptance matrix](../../docs/PHYSICAL_ACCEPTANCE_1_5.md) when the owner authorizes a three-device session.
