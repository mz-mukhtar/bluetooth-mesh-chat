# Local workstation setup (Phase 1)

The starter is designed for a Linux workstation (also usable on macOS/Windows). Do not assume a particular Android Studio version, JDK, phone model, or installed SDK before inspecting them. No secrets or local paths are provided.

## Extract and open

```bash
unzip bluetooth-mesh-chat-starter.zip
cd bluetooth-mesh-chat
git init
git add .
git commit -m "Phase 0 baseline"
python3 scripts/check_repository.py
```

Download Android Studio through the official distribution if unavailable, install a compatible Android SDK platform/build tools/platform-tools. JDK 17 is a known example for recent Android Gradle Plugin compatibility; check the selected AGP/Gradle/JDK matrix rather than guessing. See S25 in RESEARCH.md. Phase 1 must pin and record the actual verified AGP, Gradle wrapper, Kotlin (including AGP's Kotlin integration if applicable), Compose/Room dependency versions, compileSdk, targetSdk, minSdk. Use Gradle version catalog or an equivalent single source; no dynamic + versions. Commit wrapper including its JAR, not local.properties or caches. Generate wrapper legitimately via trusted tooling; no download from arbitrary third-party mirror.

Check environment without changes:

```bash
java -version
echo "$ANDROID_HOME"
echo "$ANDROID_SDK_ROOT"
command -v adb || true
adb version
adb devices -l
```

If SDK/adb not on PATH, use Android Studio SDK Manager and add platform-tools to PATH. Phase 1 agent must present exact missing prerequisites; do not pretend an Android build passed without SDK.

## Physical phones

Owner supplies at least three Android smartphones (A/B/C), preferably different OEMs and Android versions. For each: confirm OS/API level, Bluetooth LE and advertiser support, GATT server + central/peripheral concurrency via test, available storage, and current battery optimization state. API 31+ provisional first target; if a phone is older, ask owner to select alternate device or authorize compatibility work. Record anonymized aliases only. Do not place real serials, MAC addresses, account names or phone numbers in repo/evidence.

1. Enable developer options and USB debugging only on participating test phones; accept USB authorization on each phone intentionally.
2. Use `adb devices -l` locally. Agents may inspect authorized test devices; no installation/reset/setting change without owner's permission.
3. When Phase 1 builds an APK, explicitly select the target serial for every command:
   ```bash
   ./gradlew assembleDebug
   ./gradlew testDebugUnitTest lintDebug
   adb -s "$DEVICE_A" install -r app/build/outputs/apk/debug/app-debug.apk
   # Repeat for B/C after authorization, not on unselected devices.
   ```
   These are target commands for the eventual scaffold; none can succeed yet because the Android project is not included at Phase 0.
4. For offline test, turn on airplane mode, then manually enable Bluetooth, ensure Wi-Fi/cellular data remain off, optionally use USB debugging. No live internet relay or account.
5. Launch app, grant relevant Bluetooth permissions, enable relay visibly. Record status, run tests, then restore device settings and disable test relay. Keep phones sufficiently charged, monitor overheating.

## Use agents

Open root repo in your coding agent (not just app/). Use prompts/PHASE_01.md exactly or a short instruction pointing to it. For Claude Code, root CLAUDE.md imports AGENTS.md. For Codex, AGENTS.md is the shared instructions. Review its plan before permitting scope or device changes.

For sequential collaboration:
- Commit baseline; create a branch for a phase.
- One agent implements and records evidence; commit reviewed changes.
- Second agent reviews the diff on another branch/worktree or after first agent finishes. Resolve issues deliberately.
- Do not allow two concurrent agents to write the same working tree.
- Owner runs or authorizes physical tests; record full evidence in tests/evidence with sanitized artifacts only.
