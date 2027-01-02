<div align="center">
  <img src="docs/assets/mesh-chat-mark.svg" alt="Mesh Chat connected M logo" width="104" />

  # Mesh Chat

  **Offline Bluetooth messaging between participating Android phones**

  Experimental Alpha · Android 12+
</div>

> [!CAUTION]
> This is a **debug-signed, debuggable experimental build** for consenting friends to test with **non-sensitive messages**. Security review and physical acceptance are incomplete. Delivery, background operation and multi-hop range are not guaranteed. Do not use it for emergencies or private conversations.

## Download APK

**[Download Mesh Chat v0.5.0-alpha for Android 12+](https://github.com/mz-mukhtar/bluetooth-mesh-chat/releases/download/v0.5.0-alpha/BluetoothMeshChat-v0.5.0-alpha.apk)** · [All releases](https://github.com/mz-mukhtar/bluetooth-mesh-chat/releases) · [SHA-256 checksums](https://github.com/mz-mukhtar/bluetooth-mesh-chat/releases/download/v0.5.0-alpha/SHA256SUMS.txt)

Download the APK from this repository's GitHub Release. On your Android phone, open the downloaded file and allow installation from that source when Android asks. Confirm the package is `org.offlinemesh.chat`. Future updates must be signed with the same test key to keep your local identity and history. The app needs Nearby devices and notification access for mesh operation; Camera is requested only when you choose QR scanning. It does not request Internet or location access.

## In development: 0.6.0-alpha

The source on `main` adds dynamic contacts with blocking, local notifications, network and route views, private groups and public channels. It is **not published**, and only single-phone checks have been run; the download above is 0.5.0-alpha, and the two versions cannot connect to each other. See the [0.6.0-alpha notes](docs/RELEASE_NOTES_0.6.0-alpha.md). The sections below describe 0.5.0-alpha.

## Get started

1. Install on each **consenting** Android 12+ device. Open the app; it creates a local cryptographic identity on that phone. No account, phone number, SIM or server is needed.
2. In **Contacts**, show your public QR. The sender scans the recipient's QR and compares the full fingerprint in person before saving. A recipient may receive a limited, unverified **message request** without saving the sender first. A request is not proof of a person's name.
3. Choose a verified contact from **Chats**, then explicitly **Start mesh**. Relaying for other users is optional in Settings. The visible foreground notification lets you stop the mesh.
4. Write up to **1024 UTF-8 bytes** of text. The app encrypts and durably queues it. **Delivered** appears only after a verified receipt from the recipient. A nearby recipient is preferred; otherwise participating relays may store and forward the encrypted envelope when links become available.

The current secure wire format needs compatible builds on the communicating devices; use this same alpha on test phones. A friend can ignore a message request, but Ignore does not block future messages. Contact identities and private messages stay in protected local storage. Removing the app or clearing its data loses that device's identity.

## What the app shows

- **Chats:** protected local conversation history, outgoing status, message requests and a Unicode composer.
- **Contacts:** public identity QR, verified key fingerprints and explicit contact management.
- **Mesh:** only this phone's observed links, local relay status, queue count and anonymous discovery observations. Diagram positions are illustrative, not physical locations.
- **Settings and About:** explicit mesh controls, relay preference, theme, local history action, developer information and dependency notices.
- **Diagnostics:** separate synthetic BLE test tools; they are not the secure chat profile.

The original M mark is shown above. This Chats image is an **illustrative privacy-redacted edit** of the running Android app: the contact label, preview and system status bar were replaced with synthetic content. It is not evidence of a new message being delivered on the release build. Additional screen captures remain pending privacy review.

<img src="docs/assets/chats-sanitized-illustrative.png" alt="Illustrative privacy-redacted Mesh Chat Chats screen in dark theme" width="260" />

## Current evidence and limits

The `0.4-6-prototype` baseline passed 109 host tests and an earlier two-phone direct encrypted request check. The Phase 5.1 source adds atomic unknown-sender admission, ignored-history removal, bounded inventory responses and arbitrary validated secure text. See [Phase 5.1 evidence](tests/evidence/phase-51-host.md) for the exact new test and device results. These checks do not prove three-device forwarding, locked-screen reliability, resistance to all hostile nearby traffic or production security.

Anyone who has your public QR can send a bounded request from a new key. Nearby peers can observe routing metadata and link activity. Static recipient keys do **not** provide forward secrecy. Android and device power policies affect background behavior. Only consenting devices should participate, and you can stop your mesh session at any time.

## Creator and feedback

Created and developed by **Mukhtar** ([@mz-mukhtar](https://github.com/mz-mukhtar)). Built in Ethiopia.

[Source repository](https://github.com/mz-mukhtar/bluetooth-mesh-chat) · [Releases](https://github.com/mz-mukhtar/bluetooth-mesh-chat/releases) · [Report a bug or give feedback](https://github.com/mz-mukhtar/bluetooth-mesh-chat/issues)

## Build and project documentation

Requires JDK 21, Android SDK Platform and Build Tools 35.0.0, and the Gradle wrapper. Build-time dependency downloads may be needed; the installed app has no runtime Internet permission.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
python3 scripts/check_repository.py
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. `mesh-core/` contains the JVM framing and routing engine. `app/` contains Compose UI, BLE GATT, the foreground service, encryption and protected SQLite. Start with [architecture](docs/ARCHITECTURE.md), [wire protocol](docs/MESH_PROTOCOL.md), [security design](docs/SECURITY_DESIGN.md), [progress and gates](docs/PROGRESS.md), [test plan](docs/TEST_PLAN.md), and the [physical acceptance matrix](docs/PHYSICAL_ACCEPTANCE_1_5.md). Contributors should read [AGENTS.md](AGENTS.md) and [CLAUDE.md](CLAUDE.md).

**Project license:** not selected. Public source visibility does not grant an open-source license.
