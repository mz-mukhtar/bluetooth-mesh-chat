# Local workstation setup (Phase 1)

## Phase 1 build prerequisites

- Android SDK Platform 35 and Build Tools 35.0.0.
- A JDK compatible with Gradle 8.11.1 and AGP 8.7.2. Bytecode targets Java 17. The audited workstation runs OpenJDK 21.0.13.1.
- Gradle wrapper 8.11.1 with the published distribution checksum, AGP 8.7.2, and Kotlin/Compose compiler 2.1.21. The app pins Activity Compose 1.10.1, Material 3 1.3.2, and Coroutines Android 1.8.1. JVM tests pin JUnit 4.13.2.
- App ID `org.offlinemesh.chat`; minimum API 31, compile/target API 35. Use the debug APK for research on consenting phones.
- First build needs access to Google Maven, Maven Central, and Gradle distribution/plugin repositories. The APK uses BLE without runtime network access. Android Studio is optional for the wrapper commands.

See the [AGP 8.7 release notes](https://developer.android.com/build/releases/agp-8-7-0-release-notes),
[Kotlin compatibility table](https://kotlinlang.org/docs/gradle-configure-project.html),
[Compose compiler setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler),
and [Gradle checksums](https://gradle.org/release-checksums/).

Use the SDK path containing `platforms/android-35` and `build-tools/35.0.0`.
On the audited workstation that is `~/Android/Sdk`. The default
`/opt/android-sdk` contains command-line tools only.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew --no-daemon :app:assembleDebug :mesh-core:test :app:testDebugUnitTest :app:lintDebug
python3 scripts/check_repository.py
"$ANDROID_HOME/build-tools/35.0.0/aapt2" dump permissions app/build/outputs/apk/debug/app-debug.apk
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Expect Nearby
Bluetooth, notifications, connected-device foreground service and wake lock
permissions. The wake lock is used only by a wake-lock assisted locked test.
Check that Android's merged manifest contains no `INTERNET` permission.

## Physical phones

Owner supplies at least three Android smartphones (A/B/C), preferably different OEMs and Android versions. For each: confirm OS/API level, Bluetooth LE and advertiser support, GATT server + central/peripheral concurrency via test, available storage, and current battery optimization state. API 31+ provisional first target; if a phone is older, ask owner to select alternate device or authorize compatibility work. Record anonymized aliases only. Do not place real serials, MAC addresses, account names or phone numbers in repo/evidence.

1. Enable developer options and USB debugging only on participating test phones; accept USB authorization on each phone intentionally.
2. Use `adb devices -l` locally. Agents may inspect authorized test devices; no installation/reset/setting change without owner's permission.
3. When Phase 1 builds an APK, explicitly select the target serial for every command:
   ```bash
   ./gradlew assembleDebug
   ./gradlew testDebugUnitTest lintDebug
   adb -s "$DEVICE_A" install --user current -r app/build/outputs/apk/debug/app-debug.apk
   # Without --user, adb installs for every account or profile on the device.
   # Repeat for B/C after authorization, not on unselected devices.
   ```
4. For offline test, turn on airplane mode, then manually enable Bluetooth, ensure Wi-Fi/cellular data remain off, optionally use USB debugging. No live internet relay or account.
5. Launch app, grant relevant Bluetooth permissions, enable the Bluetooth lab visibly. Record status, run tests, then restore device settings and stop the lab. Keep phones sufficiently charged, monitor overheating.

## Use agents

Open root repo in your coding agent (not just app/). Use prompts/PHASE_01.md exactly or a short instruction pointing to it. For Claude Code, root CLAUDE.md imports AGENTS.md. For Codex, AGENTS.md is the shared instructions. Review its plan before permitting scope or device changes.

For sequential collaboration:
- Commit baseline; create a branch for a phase.
- One agent implements and records evidence; commit reviewed changes.
- Second agent reviews the diff on another branch/worktree or after first agent finishes. Resolve issues deliberately.
- Do not allow two concurrent agents to write the same working tree.
- Owner runs or authorizes physical tests; record full evidence in tests/evidence with sanitized artifacts only.

## Combined sprint host additions

Phase 4–5 retains the pinned SDK and dependencies. Build `0.4-5-prototype` with the existing Gradle command. Database version 2 adds an encrypted, capped endpoint history archive and migrates version 1 without deleting queues, pins or keysets. The current build restricts the secure service to fixed synthetic test traffic. Review [Phase 4](../tests/evidence/phase-04-host.md), [Phase 5](../tests/evidence/phase-05-host.md) and [final integrated verification](../tests/evidence/phase-45-final.md) before any owner-authorized device session.

Use the same SDK 35, Java and Gradle versions. First build needs Maven downloads for Tink Android 1.24.0, ZXing core 3.6.0, CameraX 1.4.2 and test-only Robolectric 4.18.1 (MIT). Robolectric additionally caches its instrumented API 35 Android jar during the first SQLite test. Allow build-time Maven access for this step. Camera permission is optional for scanning a contact in the encrypted diagnostic session. The APK has no network permission. See [dependency review](SECURITY_DESIGN.md).

Phase 5.1 uses version `0.5.0-alpha` (code 6). Run the full Gradle command above and inspect signature, manifest, and SHA-256 before installing. The only configured signing workflow remains the local Android debug key. Upgrades on previously tested devices must use the same signer and `adb install --user current -r` with a deliberately selected serial; never uninstall or clear data. The alpha permits controlled arbitrary text in the secure profile, but physical and owner security acceptance are still pending. Do not use it for sensitive communication.
