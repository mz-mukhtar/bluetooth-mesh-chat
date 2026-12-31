# Test run P1-HOST-CORRECTIVE-20261231

- Date/time/timezone: 2026-12-31, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Claude Code.
- Phase / test IDs: P1; host portions of T01/T02 and JVM logic relevant to T04–T08.
- Commit/build type/version/config: `2753cb0` on branch `phase-1-ble-foundation`, on top of checkpoint `0f96d81`, debug `0.1-lab`. The checks ran on this source before it was committed, and a fresh clone was built afterwards.
- Test consent/authorization: owner authorized corrective implementation and workstation verification only.
- Environment: simulated (JVM) and host build. Linux x86_64, OpenJDK 21, SDK Platform 35, Build Tools 35.0.0, Gradle 8.11.1.
- Device aliases/model/OS/API: none used. No ADB command, install or phone test.
- Status: host checks PASS; all physical portions NOT RUN.
- Owner acceptance: pending.

## Dispositions of the [independent review](phase-01-independent-review.md)

| Finding | Disposition | Change | Host evidence | Still needs a phone |
|---|---|---|---|---|
| H3 locked-test timer | Corrected in the test instrument | Separate natural-sleep and wake-lock assisted runs (D20); late slots reported once with lateness and CPU sleep time | `LabControllerTest` with separate uptime and elapsed clocks | Whether a natural-sleep phone runs slots at all |
| H4 target lost on reconnect | Fixed for scheduled slots | Run holds the peer session UUID and resolves the current link per slot | Reconnect, absent-peer and next-peer cases | Real duplicate replacement and reconnect |
| M1 foreground start | Fixed in source | `startService` from the visible screen, then `startForeground` (D21); stray commands stop the service | Blocked, refused and failed-start cases | Android's actual behaviour (T05) |
| M3 Bluetooth state | Fixed in source | State receiver halts the session and releases radio, timers and wake lock | Halt and release cases | Broadcast delivery, including asleep (T05) |
| M6 coverage | Partially resolved | 41 tests added | See below | `BleTransport` and the Android parts of `LabService` have no automated tests |
| L8 uncommitted work | Resolved | Checkpoint and corrective commits | Fresh clone of `2753cb0` builds and passes | Debug installation (T02) |

H1, H2, M2, M4 and M5 are unchanged and open as K16–K20 in the [risk register](../../docs/RISKS_AND_OPEN_QUESTIONS.md). No new source evidence confirmed them. L1–L7 are recorded there with proposed phases.

While correcting H3, a further edge was found and fixed: a fatal send error during a slot left one timer scheduled after cleanup, which could later end a new assisted run early. `fatalFailureDuringASlotSendLeavesNoTimerBehind` failed with the guard removed and passes with it.

## Commands and outcomes

All Gradle commands ran with `--offline --no-daemon`, `ANDROID_HOME="$HOME/Android/Sdk"`, and a scratch copy of the earlier isolated Gradle cache.

| Command | Outcome |
|---|---|
| `:app:assembleDebug :mesh-core:test :app:testDebugUnitTest :app:lintDebug --rerun-tasks` | PASS, exit 0, 55 of 55 tasks executed |
| Same tasks on a fresh copy of tracked and nonignored files | PASS, exit 0, 55 of 55 tasks executed |
| JVM tests | PASS, 49 tests, 0 failures, errors or skips: `mesh-core` 30 (6 `AssemblyTest`, 4 `FakeTransportTest`, 16 `LabLinkTest`, 4 `LabWireTest`), app 19 (`LabControllerTest`) |
| Lint | PASS, 0 errors, 2 warnings (target API 35, Activity Compose 1.10.1) |
| `apksigner verify --verbose` | PASS, APK Signature Scheme v2, debug signer |
| `aapt2 dump badging` | Package `org.offlinemesh.chat`, minimum API 31, target API 35 |
| `aapt2 dump permissions` | Bluetooth scan (`neverForLocation`), advertise, connect; notifications; foreground service and connected-device type; **`WAKE_LOCK` (new)**; app-scoped AndroidX receiver permission |
| Manifest search for `INTERNET`, `ACCESS_NETWORK_STATE`, location | PASS, none |
| `:app:dependencies --configuration debugRuntimeClasspath` | PASS, no HTTP, RPC, analytics or Play services library; only `junit` added, test scope |
| Source search for `java.net`, sockets, URLs, connectivity APIs | PASS, no matches |
| `python3 scripts/check_repository.py`, `git diff --check` | PASS, exit 0 (documentation consistency only) |

A fresh `git clone` of `2753cb0` ran the same build, test and lint tasks: PASS, 49 tests, 0 lint errors, 1 warning (target API 35).

At checkpoint time `git diff --cached --check` reported CRLF line endings in the standard `gradlew.bat`. It was committed unchanged.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`, 22,406,421 bytes, SHA-256
`90b8804c119d7bac953b6458c236fca7420a7ece4bba0839eb21a13e9f8fcdc6`.
It replaces the APK recorded in [the first host run](phase-01-host.md).

## Limitations

- The fake platform models `Handler` timing. It is not evidence of Android sleep, wake lock, Doze or OEM behaviour.
- A fixture in flight when its link drops or is replaced is not retried; LAB_V0 has no retries. It shows as a transmit attempt without acceptance.
- A slot that falls while the peer is between links is skipped. Later slots use the new link.
- If the peer restarts its lab it gets a new session UUID, and an armed run will not adopt it.

## Owner direction after this run

The owner made natural-sleep testing the primary T07 evidence and wake-lock
assisted testing supplementary (D22). No T07 case has been run.
