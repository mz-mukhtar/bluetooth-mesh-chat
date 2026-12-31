# P3-HOST-20270101

- Codex, 2027-01-01 EAT, host sprint approximately 01:22–01:43. Owner-authorized combined development. Branch `phase-2-3-mesh-security` from `08c114d`. Phase 2 `11b9111`, Phase 3 `e1c7aee`, reviewed corrections and APK source `f57fa3a`.
- R01–R09, R11–R14, R16–R17 within P1 regressions and P2/P3 scope. T09–T25 host checks PASS. Physical tests, ADB, installs, power and radio measurements NOT RUN. All owner gates pending.
- Linux x86_64, OpenJDK 21.0.13.1, Gradle 8.11.1, Kotlin 2.1.21, AGP 8.7.2, SDK and Build Tools 35.0.0, Robolectric 4.18.1 Android API 35 SQLite. No phone or emulator. Synthetic content only.
- Debug `org.offlinemesh.chat` version 3 / `0.3-secure-lab`, min API 31, target 35. APK `app/build/outputs/apk/debug/app-debug.apk`, 30,670,948 bytes. SHA-256 `c4f5a3153fbb0c3a5b978249d7ee6f2452e4f3fdfc413a31237667815f2b6495`.

## Reproduction

In the repository root with the copied Phase 1 cache, after initial online build-time dependency resolution:

```sh
export ANDROID_HOME=/home/theguy/Android/Sdk
export ANDROID_SDK_ROOT=/home/theguy/Android/Sdk
export GRADLE_USER_HOME=.gradle/sprint
./gradlew --console=plain --offline :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --rerun-tasks
./gradlew --console=plain --offline :app:dependencies --configuration debugRuntimeClasspath
apk=app/build/outputs/apk/debug/app-debug.apk
bt=/home/theguy/Android/Sdk/build-tools/35.0.0
"$bt/apksigner" verify --verbose "$apk"
"$bt/aapt2" dump badging "$apk"
"$bt/aapt2" dump permissions "$apk"
"$bt/aapt2" dump xmltree "$apk" --file AndroidManifest.xml
"$bt/aapt2" dump xmltree "$apk" --file res/xml/data_extraction_rules.xml
sha256sum "$apk"
stat -c %s "$apk"
python3 scripts/check_repository.py
git diff --check 08c114d..HEAD
git diff --cached --check
git status -sb
```

All final checks exit 0. 55 Gradle tasks executed. Lint 0 errors, 6 warnings (target 35 and newer versions available for three CameraX components, Activity Compose and Material 3). Build packaged the CameraX native libraries without symbol stripping. APK verifies v2 with one signer. Manifest includes Bluetooth scan with neverForLocation, advertise, connect, notifications, connected-device foreground service, wake lock, optional QR camera and app-scoped receiver permission. No INTERNET, network-state or location permission. Non-exported lab service. Backup disabled, both cloud and transfer rules exclude root, files, database and shared preferences. Runtime graph includes Tink Android 1.24.0, Gson 2.13.2, ZXing 3.6.0 and CameraX 1.4.2. No analytics, Play services, HTTP stack or Robolectric in app dependencies.

Early iterations had a missing offline test dependency, Kotlin constructor scope errors and an incorrect negative receipt test. Resolved dependencies online, fixed Vault fields and corrected the test to use a receipt actually addressed to B for A's original message. B may legitimately carry a receipt addressed to A. Initial integrated run passed 85 tests. First SQLite test fetched the instrumented Android jar. Final offline rerun includes review corrections.

## Results

98/98 tests passed, zero failures, errors and skips in Gradle XML. 48 core, 50 app.

| Suite | Passed | Expected and observed |
|---|---:|---|
| Original Phase 1 | 64 | 45 core transport and 19 service-controller regressions |
| MeshLinkTest | 3 | Mode separation, MTU 23 fragmentation, greeting deadline |
| RouterTest | 19 | One-, two- and three-link paths, failover, partition/rejoin, cycles, duplicate/conflict, inventory, rollback, expiry, 256-row pressure, 4096 replay slots, rate and retry bounds, 4000 random parser inputs |
| SecurityTest | 11 | Real library keys and cryptographic randomness with deterministic routes and payloads. A→B→C and receipt via B, B unable to decrypt even with correct context, one endpoint history row. QR bitmap round-trip, malformed and changed pins, protected restart, lost key, signing vectors, tamper at every byte, wrong HPKE context with valid signature, 2000 random envelopes, forged and replayed receipt rejection |
| SqlJournalTest | 1 | SQLite trigger aborts second insert. Reopen finds neither record. Retry commits inbox plus receipt. Reopen and duplicate leave two records. Protected rows lack the fixture string. Software test wrapping key |

T25 independent read-only source review of `08c114d..e1c7aee` identified five issues and one pin-replacement concern. Corrections in `f57fa3a` add a 12-second mesh greeting deadline and invalid-peer cleanup, atomic channel selection, rollback pause and recovery, duplicate labeling, terminal receipt accounting and suspension of removed-key sends. Tests cover greeting, rollback, receipt status and old-key suppression. The reviewer rechecked all six findings against the committed corrections and found them addressed. Channel dispatch and UI event ordering still need phone validation.

The [security design](../../docs/SECURITY_DESIGN.md) records the exact suite, dependencies and limitations. Open evidence includes three-phone direct/forced/delayed paths with controls, protected storage and log inspection on B, device Keystore, invalidation, QR camera and lock behavior. No forward secrecy, anonymity or reliability claim. Follow the [combined procedure](../../docs/FIELD_TEST_GUIDE.md#combined-03-secure-lab-phone-acceptance) after authorization.
