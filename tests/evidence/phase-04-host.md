# Phase 4 host checkpoint

- Date and environment — 2027-01-01, Linux host, JDK 21, Android SDK and Build Tools 35, no device or ADB.
- Authorization — combined Phase 4–5 sprint. Physical T26–T33 and earlier gates deferred, owner acceptance pending.
- Scope — R04, R08, R14, R15 and R17. Session generation rejects obsolete fatal and transport callbacks. Repeated Stop is idempotent. Secure actor checks the durable queue every five seconds while idle and records bounded recovery and expiration counts. Existing filtered scan, bounded GATT connections, explicit opt-in and natural-sleep test remain.
- Command — `env GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.
- Outcome — PASS. 100 JVM tests, zero failures or skips, including 64 Phase 1 regressions. Lint 0 errors and 6 version warnings. APK built. `python3 scripts/check_repository.py` and `git diff --check` passed.
- Limits — Host tests cover lifecycle and durable state. Locked reception, discovery, relay, energy, OEM restrictions, process interruption and battery remain NOT RUN on physical devices.
