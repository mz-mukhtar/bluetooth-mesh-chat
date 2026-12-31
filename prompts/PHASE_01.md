# Phase 1 task prompt — Android BLE foundation

You are the implementation agent for the offline Bluetooth Mesh Chat repository. The owner will explicitly authorize this phase. Read AGENTS.md and the mandatory documents in its order, inspect Git state and do not override documented decisions just because this prompt is shorter than those docs. Verify Phase 0 owner acceptance or request it. Do not start Phase 2.

## Goal

Build a real installable debug Android project with a two-device offline, bidirectional BLE lab transport, visible mesh service, filtered discovery and early locked-screen feasibility check. No autonomous mesh forwarding yet. Synthetic messages only; no real chat or claims of encryption.

## Step 1 — inventory and plan

- Identify local Android SDK/Studio/Gradle/JDK/adb and available authorized device aliases/API levels. No device setting changes or install without permission.
- Confirm minSdk31 only if all three phones support it. Otherwise present options to owner before pinning. Verify compatible AGP/Kotlin/Gradle/Compose and official current API docs; use reproducible Gradle wrapper, pin dependency versions and SDK targets. Record chosen versions, manifest, package working name and build commands.
- Map changes to R01/R02/R08/R13/R14/R17 and T01–T08. Ask about unknown physical constraints; separate blockers from implementable work.

## Step 2 — implementation

- Create native Kotlin/Compose Android scaffold (app placeholder becomes real project); pure Kotlin/JVM mesh-core with transport port and fake transport for unit tests. Keep Android BLE API behind adapter. No runtime cloud/INTERNET permission, no server, no external analytics.
- Minimal diagnostic UI: explicit enable/stop, permissions, capability status, local test alias, peer list/ready state, fixed/numbered synthetic send buttons, link/frame events and errors. No copied messenger UI and no unencrypted real-user input. Radio lifecycle owned by user-started foreground service; verify appropriate current FGS type/permissions, notification and stop action. Respect user stop/revoke.
- Implement advertising and service UUID filtered scan, both GATT server and client, role capability and errors, service discovery/CCCD, write/indication and proper async operation queue. Use actual negotiated payload capacity. Add bounded chunk framing/reassembly and test fixtures; pin or document any adjustments to v0 UUIDs/types/framing before tests.
- Mutual HELLO and duplicate link handling; bounded connection attempts, timeouts and cancel/stop cleanup. Direct send only, lab link commit acknowledgment distinct from endpoint delivery, no relay logic beyond interfaces.
- P1 doesn't persist actual chats or implement real identity/crypto. A persistent relay queue and routing are Phase 2; secure identity Phase 3. Implement only what's necessary to test transport safety and lifecycle.

## Step 3 — verify

Execute scaffold build, unit tests, lint and applicable instrumentation; record exact commands and results. Verify T01–T08 on approved actual devices; direct A↔B and B↔C capability if possible. Confirm only Bluetooth is enabled. Include both existing link and new-peer discovery while screens off, with notification visible. Record relevant API/OEM restrictions, MTU and errors. If phones or permission unavailable, give owner exact manual steps and mark physical tests BLOCKED or NOT RUN, not pass. Do not proceed if locked discovery fails until owner reviews evidence.

## Deliverables

Real Gradle project, debug APK path after actual build, BLE adapter + pure interfaces, minimal lab UI, tests, protocol adjustments and setup/version docs, evidence and updated progress/risks/decisions. Return concise summary with changed files, results, limitations, commands and required owner approval. Stop at the Phase 1 gate.
