# Combined Phase 4–5 final host verification

- Date/operator: 2027-01-01, Codex. Branch `phase-4-5-reliability-ux`; source checkpoint `529114c` from baseline `a1c9471`. No remote push, ADB, installation or physical test.
- Phase checkpoints: `fcd7d93` lifecycle and recovery, `1c0b9d2` messaging UI and protected history, `529114c` independent review corrections. The [read-only independent source review](phase-45-independent-review.md) recorded six findings, all corrected in the last checkpoint.
- Requirements exercised: R04, R08–R11, R14–R15 and R17. Automated portions of T26–T38 only. All Phase 1–5 phone gates and owner acceptance remain pending.

## Commands and results

| Check | Command or method | Result |
|---|---|---|
| Full tests, lint, APK | `env GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | PASS, 55 tasks, 104 JVM tests, 0 failures, 0 skips. The original 98 Phase 1–3 tests remain. Lint: 0 errors, 6 version warnings. |
| Clean source copy | `git archive 529114c` into `/tmp/mesh-clean-JR1LlD`, same offline Gradle task list with the shared cache | PASS, 55 executed tasks, 104 tests, lint and APK. Temporary copy is not the deliverable artifact. |
| Dependency graph | Offline `:app:dependencies --configuration debugRuntimeClasspath` | PASS. Existing pinned Tink Android 1.24.0, CameraX 1.4.2, Compose Material3 1.3.2 and Kotlin 2.1.21 resolved; no added dependency. |
| Signature | Android Build Tools 35 `apksigner verify --verbose` | PASS, one Android debug signer, APK signature v2. |
| Manifest | `aapt dump permissions` and `aapt dump xmltree` | Min API 31, target API 35, version code 4. `connectedDevice` service is private. No INTERNET, network-state or location permission. `allowBackup=false`; packaged cloud and device-transfer rules exclude root, databases, files and shared preferences. |
| Repository | `python3 scripts/check_repository.py`, `git diff --check a1c9471..HEAD`, clean `git status` | PASS. Checker validates structure and links, not radio behavior. |

## Deliverable and limits

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`, `0.4-5-prototype`, 31,358,187 bytes. SHA-256 `0e2e5897f2fa393b34acff7c52f98287985d1366f69a278f5e72b103471ad137`.

The service only transmits the fixed synthetic secure fixture. The insecure direct lab remains a separate profile. Local history stores at most 256 encrypted endpoint entries and the UI loads at most 120. Verified contacts remain limited to four existing slots. Static recipient keys do not provide forward secrecy; routing metadata remains observable. Current Android battery policy, screen-off BLE, physical notification privacy, camera scanning, layout/accessibility, Keystore invalidation and full-disk handling need device evidence. No physical test or security gate is accepted by this host result.

Use the [consolidated three-device procedure](../../docs/PHYSICAL_ACCEPTANCE_1_5.md) in a later owner-authorized session. It preserves all deferred Phase 1–5 cases and requires integrated-build regression of earlier A/B results.
