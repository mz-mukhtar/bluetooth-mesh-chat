# Android app placeholder

Phase 0 intentionally does not contain a fake Gradle project, APK, or application implementation. Phase 1 must create the actual native Kotlin/Compose project and pin compatible toolchain versions after inventorying the owner's Android SDK and phones. See docs/LOCAL_SETUP.md, docs/ARCHITECTURE.md and prompts/PHASE_01.md.

Suggested package convention: a temporary reverse-domain namespace such as org.offlinemesh.chat (owner may choose a real application ID before distribution). Keep the app shell in this directory; pure modules may live alongside it in the root Gradle project. Do not treat the name as a registered brand or authority.
