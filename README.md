# Bluetooth Mesh Chat

An Android prototype for offline, phone-to-phone messaging over Bluetooth Low Energy. Participating phones can send, receive, and voluntarily relay encrypted messages. A nearby recipient is preferred; otherwise the app can store an envelope and forward it when another participating phone becomes reachable.

> [!IMPORTANT]
> This is a **development build**. It sends a fixed synthetic fixture only. Physical Bluetooth and security acceptance are still pending, so it is not ready for personal conversations, emergencies, or public deployment.

## How it works

```mermaid
flowchart LR
    A[Sender A] -->|Direct when reachable| C[Recipient C]
    A -->|Encrypted envelope| B[Opted-in relay B]
    B -->|Store, carry, forward| C
    C -.->|Authenticated delivery receipt| A
```

- **Fully offline at runtime.** No account, SIM, server, internet relay, or location permission is required.
- **Direct first.** An available recipient receives the message without an intermediate phone.
- **Bounded forwarding.** Message IDs, hop limits, expiry, duplicate suppression, rate limits, retries, and persistent queues constrain mesh traffic.
- **Endpoint encryption.** Tink HPKE protects the payload, Ed25519 authenticates the sender, and verified QR contact keys define the recipient. Relays forward opaque envelopes.
- **Honest delivery states.** A GATT write or relay acceptance does not mean delivery. Only a verified recipient receipt marks a message Delivered.
- **User control.** The mesh uses a visible, user-started foreground service. Relaying is optional and Stop releases radio operations.

The current app has **Chats, Contacts, Settings, and Diagnostics** screens. Chats and contacts use protected local storage; Diagnostics retains the synthetic transport tests. The secure service accepts only `fixture-0001` in this build, even if another draft is entered in the composer.

## Project status

| Milestone | Software status | Acceptance status |
|---|---|---|
| Phase 1 · BLE transport | Implemented; earlier two-device screen-on regression passed | Remaining offline, locked-screen, lifecycle, and third-device checks pending |
| Phase 2 · Mesh routing | Implemented; deterministic host tests passed | Three-device radio tests pending |
| Phase 3 · Secure envelopes | Implemented; host crypto and receipt tests passed | Physical and security acceptance pending |
| Phase 4 · Background reliability | Implemented; host lifecycle tests passed | Screen-off, Doze, recovery, and power measurements pending |
| Phase 5 · Messaging UX | Implemented as a synthetic-only prototype | Physical UI and accessibility checks pending |

The integrated `0.4-5-prototype` checkpoint passed **104 JVM tests**, Android lint with **0 errors**, APK assembly, a clean-copy build, signature and manifest inspection, and an independent source review. These results are software evidence; they do not establish locked-screen radio reliability or physical multi-hop delivery. See [progress](docs/PROGRESS.md), [final host evidence](tests/evidence/phase-45-final.md), and the [deferred acceptance matrix](docs/PHYSICAL_ACCEPTANCE_1_5.md).

## Build and test

Requirements: JDK 21, Android SDK Platform 35 and Build Tools 35.0.0. The Gradle wrapper uses Gradle 8.11.1. A first build needs access to the build dependency repositories; the installed app has no runtime internet permission.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
python3 scripts/check_repository.py
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. APKs, local keys, build outputs, and raw private evidence are excluded from Git. For workstation-specific setup, see [docs/LOCAL_SETUP.md](docs/LOCAL_SETUP.md). Installation and device testing require a separate, owner-authorized session on consenting phones.

## Code and documentation

| Path | Purpose |
|---|---|
| [`mesh-core/`](mesh-core/) | Pure Kotlin/JVM framing, routing, limits, and testable protocol logic |
| [`app/`](app/) | Compose UI, BLE GATT adapter, foreground service, cryptography, and protected SQLite storage |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Components and data flow |
| [`docs/MESH_PROTOCOL.md`](docs/MESH_PROTOCOL.md) | Wire format and bounded forwarding rules |
| [`docs/SECURITY_DESIGN.md`](docs/SECURITY_DESIGN.md) | Identity, encryption, receipts, threat model, and limitations |
| [`docs/TEST_PLAN.md`](docs/TEST_PLAN.md) | Test IDs and phase gates |
| [`tests/evidence/`](tests/evidence/) | Recorded host and physical results, with deferred tests kept visible |

Contributors should read [AGENTS.md](AGENTS.md) and [CLAUDE.md](CLAUDE.md) before changing code. The [project plan](docs/PROJECT_PLAN.md), [requirements](docs/REQUIREMENTS.md), and [decision register](docs/DECISIONS.md) govern scope and acceptance.

## Security and limitations

Contact fingerprints must be compared in person before pinning; changed keys require explicit re-verification. Static recipient keys do **not** provide forward secrecy, and nearby devices can observe some routing metadata. Android background behavior varies by device and power policy. Queueing does not guarantee delivery. The debug build must not be used for real personal communication until the physical and security gates are reviewed and accepted.

License: not yet selected.
