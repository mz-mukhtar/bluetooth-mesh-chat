# Phase 5.1 controlled alpha verification — 2027-01-01

## Scope and source

- Branch: `message-requests` at the pre-checkpoint working tree based on `cc8e7d1` (`main` at the start). Final commit and release references are recorded in Git and the release page.
- Owner-authorized work: arbitrary validated secure text, original application-wide UI, About, data-preserving upgrades on phone A and tablet B, and an experimental GitHub prerelease after review.
- Prior baseline: `0.4-6-prototype`, 109 JVM tests and an A/B direct encrypted message-request smoke test. See [the physical evidence](phase-45-two-device-smoke.md). The [independent source review](message-requests-independent-review.md) covers that uncommitted baseline; fixes were made for atomic admission, Ignore history, unverified link claims and bounded inventory responses.
- No Phase 1–5 owner or physical acceptance is granted by this record. Phase 6 remains unstarted.

## Pre-review candidate host verification

The results below apply to committed candidate `1a8cbc2` and its APK. The subsequent [independent review](phase-51-independent-release-review.md) identified release blockers. Corrections are in the working tree and must receive a fresh full run, new APK hash and device upgrade before this artifact can be published. The candidate hash below must not be used as the release checksum.

## Corrected release candidate verification

- Command: `GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline --rerun-tasks :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
- Result: PASS on 2027-01-01, 55/55 actionable tasks executed, **118 JVM tests** (48 core, 70 app), zero failures or skips. Lint: 0 errors, 7 warnings. The first run after review failed one previous test because it still assumed the old five-minute post-cap retry; the test was updated to advance the documented hourly cooldown, and the full rerun passed. No regression test was deleted or skipped.
- APK: `app/build/outputs/apk/debug/app-debug.apk`, `org.offlinemesh.chat`, version `0.5.0-alpha` code 6, minimum API 31, target 35. Size **31,181,249 bytes**; SHA-256 **`91378056f1169fc4629d46ab9be240a01b8c042bf853e2c70b07579b00d31c0b`**. The original debug certificate remains in use; v2 signature verified. Permissions inspection again found no Internet, network-state or location permission. Backup remains disabled.
- Newly authorized third device C: Samsung SM-A165F, API 36, active Android user 0. It was the only connected ADB device, initially unauthorized; the owner approved USB debugging. No previous Mesh Chat package was installed. `adb install --user current -r` returned `Success`; package metadata matches version code 6/name `0.5.0-alpha`. The app launched, its process remained running, and no app fatal exception appeared in the inspected AndroidRuntime window. No message, relay or locked-screen test was performed. Phone A and tablet B remain on the pre-review candidate because they were not connected during the corrected build check; they need a compatible upgrade before controlled cross-device tests.
- The [independent review record](phase-51-independent-release-review.md) lists the findings and corrections. Source inspection found no new network or location permission. Remaining physical and security gates stay open.
- Committed clean-copy check: `git archive a4e2331` into `/tmp/mesh-clean.tl7wuy`, then the same pinned offline Gradle cache with `:mesh-core:test :app:testDebugUnitTest :app:assembleDebug`: PASS, 45 actionable tasks, build successful. `:app:dependencies --configuration debugRuntimeClasspath`: PASS; inspected runtime graph retains Tink Android 1.24.0, AndroidX, Kotlin and the local `mesh-core`, with no added network or analytics SDK. `python3 scripts/check_repository.py` and `git diff --check`: PASS.

| Check | Command or method | Result |
|---|---|---|
| Full suite, lint, APK | `GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline --rerun-tasks :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | PASS; 55 actionable tasks, 48 core + 66 app = **114 tests**, zero failures or skips. Lint 0 errors, 7 warnings (dependency versions, old target API, adaptive-icon SDK qualifier). |
| Repository links and scope | `python3 scripts/check_repository.py` | PASS after this record was added. |
| Whitespace | `git diff --check` | PASS. |
| APK signature | SDK 35 `apksigner verify --verbose --print-certs` | PASS, v2 signature, one signer; existing Android debug certificate SHA-256 `55c4af95ff1e9b58337fd700e1c28b7d50f19aae854e9a7cce22bc576a78453e`. |
| APK package/API | SDK 35 `aapt dump badging` | `org.offlinemesh.chat`, version `0.5.0-alpha` code 6, minimum API 31, target 35. |
| Runtime permissions | SDK 35 `aapt dump permissions` | Camera, Bluetooth scan/advertise/connect, notifications, foreground connected-device service and wake lock. No Internet, network-state or location permission. |
| Backup | Manifest and `data_extraction_rules.xml` inspection | `allowBackup=false`; extraction excludes app data. |
| APK hash/size | `sha256sum`, `stat` | `6fce0a449523c99b2bf809fcffa7b8d110e5640343091dd0ad3e73a37a3d3bb1`; 31,181,249 bytes; `app/build/outputs/apk/debug/app-debug.apk`. |

Tests added or strengthened cover Unicode including Amharic, Arabic and emoji; exact UTF-8 byte limits; empty, malformed and oversized text; encrypted round trip; transactional unknown-sender admission rollback; Ignore history removal with replay preservation; bounded inventory responses; and persisted theme/relay preferences. The app retains the existing routing, receipt, recovery and Phase 1 transport regression suites. These are host tests, not physical Bluetooth evidence.

## Authorized device upgrade smoke

| Device | Action | Observed result |
|---|---|---|
| A · Samsung SM-S938B | `adb install --user current -r` for active user 0 with the exact APK above; launch and app-specific crash check | Version code 6/name `0.5.0-alpha`, same package and prior signer, first-install timestamp retained, process running, no app crash in inspected AndroidRuntime window. Earlier post-upgrade screen check found existing identity, a contact and chat history intact. The conversation keyboard layout was corrected and visually checked before the final rebuild. |
| B · Samsung SM-T733 | Same data-preserving upgrade for active user 0 after owner explicitly authorized the tablet; launch and app-specific crash check | Version code 6/name `0.5.0-alpha`, first-install timestamp retained, process running, no app crash in inspected AndroidRuntime window. |

No uninstall, data clear, second Android user installation, app-permission modification or other device installation was performed. Private screenshots and raw device identifiers remain outside the repository. A/B upgrade and launch do not prove the new build's end-to-end messaging, locked background behavior, three-device relaying or UI accessibility. Full field acceptance remains [pending](../../docs/PHYSICAL_ACCEPTANCE_1_5.md).

## Release limits

This exact APK is **debug-signed and debuggable**. The project has not selected a source license. Its static recipient key design lacks forward secrecy; link and routing metadata remain observable; unknown senders can submit bounded requests; Ignore is not a network block; and mixed wire versions may not communicate. Controlled, non-sensitive testing only. No production security or delivery guarantee is claimed.
