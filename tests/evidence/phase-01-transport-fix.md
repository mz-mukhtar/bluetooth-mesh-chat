# Test run P1-HOST-FIX-20270101

- Date/time/timezone: 2027-01-01, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Claude Code.
- Phase / test IDs: P1; host logic relevant to T04, T06, T08.
- Commit/build: pre-fix checkpoint `681e23d` plus uncommitted corrections; debug `0.2-lab` (versionCode 2).
- Environment: simulated (JVM) and host build. No device was operated for this work.
- Status: host checks PASS; every physical check of this build NOT RUN.
- Owner acceptance: pending.

## Causes, from [the smoke run](phase-01-smoke-two-device.md)

| Defect | Confirmed | Not established |
|---|---|---|
| 1 KiB from the central failed 4/4 | On one connection the client reported MTU 517 at 00:09:33.811 and the server 512 at 00:09:33.856. The same split appeared on every connection | Which limit the server applied. Leading explanation: the real ATT MTU is 512, so a 512-byte write (515-byte request) is invalid. Alternative: the MTU is 517 and the server stack refuses or truncates 512-byte values. No log shows the rejection. One failure also logged a malformed frame on the receiver |
| Phantom incoming links (H1) | Server callback for the device's own outgoing connection | — |
| Duplicate redialling (M2) | Repeated dials and closes on the peripheral side | That the address difference is the only trigger (addresses were masked) |
| Stale Ready after peripheral Stop (H2) | Service change delivered, no disconnect, peer Ready 79 s later | Behavior on other Android versions |

## Changes

- `ValueSize`, HELLO capacity and `LabLink.updateMtu`: wire version 1, 180-byte provisional cap.
- `ServerAdmission` and the CCCD write handler: links admitted on subscription; no cancel for unsubscribed connections.
- `PeerAddressBook` and the scan filter: no dial to a linked peer's known address.
- `onServiceChanged`: drop every link to that device.
- Shared connections: dropping one of two links to a device neither cancels nor disconnects the physical connection; the client is set aside and closed with the last link.

## Regression tests

`TransportCapacityTest` (9) carries packets only up to the smaller reported MTU. `LinkPolicyTest` (7) covers admission and address memory. Old behaviour was put back temporarily to confirm the tests catch it:

| Mutation | Failing tests |
|---|---|
| Original sizing: local MTU only, up to 512 | 7, including `observedClient517AndServer512CarryOneKibibyteBothWays` |
| Cap kept, peer capacity ignored | `everyMtuPairingFitsTheRealLink`, `lateMtuReportRaisesTheLimitFromTheNextTransferOnly` |
| No memory of linked addresses | 3 `LinkPolicyTest` cases |
| Admission ignores an existing link | `repeatedSubscriptionAndFullTableCreateNoLink` |

Not covered by any automated test: the adapter wiring in `BleTransport`, including that a connection report creates no link, the service change handler and the shared-connection handling.

## Commands and outcomes

Gradle with `--offline --no-daemon` and `ANDROID_HOME="$HOME/Android/Sdk"`.

| Check | Outcome |
|---|---|
| `:app:assembleDebug :mesh-core:test :app:testDebugUnitTest :app:lintDebug --rerun-tasks` | PASS, 55 tasks |
| Same on a clean copy of tracked and nonignored files | PASS, 55 tasks |
| JVM tests | 64 passed, 0 failed or skipped (app 19, `mesh-core` 45) |
| Lint | 0 errors, 2 warnings (target API 35, Activity Compose 1.10.1) |
| `apksigner verify` | PASS, v2 |
| Permissions | Unchanged from `0.1-lab`; no Internet, network-state or location |
| Dependencies | None added |
| `check_repository.py`, `git diff --check` | PASS |

APK: `app/build/outputs/apk/debug/app-debug.apk`, 22,422,805 bytes, SHA-256
`fc9030b18c0ff70d99fe7d822a7fc67727115444b3d5e6cb788996fdee813fe7`.

## Remaining physical acceptance

Run the [regression procedure](../../docs/FIELD_TEST_GUIDE.md#transport-correction-regression-build-02-lab),
then T01–T08 including the [T07 cases](../../docs/FIELD_TEST_GUIDE.md#t07-locked-screen-cases). C has not been used.
