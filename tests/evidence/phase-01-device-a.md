# Test run P1-DEVA-20261231

- Date/time/timezone: 2026-12-31, about 23:26–23:40, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Claude Code over ADB. The owner accepted the permission and Bluetooth prompts on the device.
- Phase / test IDs: P1; single-device portions of T02, T03 and T08.
- Commit/build type/version/config: debug `0.1-lab`, source of `2753cb0` (the later commit `c94049c` changes documentation only). APK SHA-256 `90b8804c119d7bac953b6458c236fca7420a7ece4bba0839eb21a13e9f8fcdc6`, matched again on the device.
- Test consent/authorization: yes. The owner authorized ADB testing on this tablet and approved removing the app from its second user account.
- Environment: physical, one device. No peer was present.
- Device alias/model/OS/API: **A**, Samsung `SM-T733` tablet, Android 14, API 34, One UI 6.1, security patch 2025-06-01, arm64-v8a.
- Radio/mesh/permissions and power/lock states: Nearby devices and notifications granted; Bluetooth turned on by the owner from the app prompt; Wi-Fi on and airplane mode off (left unchanged); USB connected and reporting external power, battery 100%; screen awake and unlocked throughout; no battery-optimization exemption.
- Topology: not applicable.
- Owner acceptance: pending.

## Setup notes

- The first connection failed at USB level (the host could not enumerate the device). It appeared after the owner reconnected it.
- `adb install` without a user argument installed the app for user 0 and also for user 10, a separate, not running account on the tablet. It was removed with `pm uninstall --user 10`. For user 0 the APK hash, data directory, data files, install time, granted permissions and running process were unchanged. [Local setup](../../docs/LOCAL_SETUP.md) now installs for the current user only.

## Observed results (single device)

These describe Device A alone. They do not pass any communication or locked-screen test.

| Check | Result | Evidence |
|---|---|---|
| Minimum API 31 | PASS | API 34 |
| Debug install and launch | PASS on A | Install succeeded; cold start 1.7 s; the screen showed the missing-permission blocker before grants |
| BLE capability | Observed | BLE feature present; app reports scanner and advertiser available |
| GATT server initialization | PASS, two sessions | Server registered and service `95143e76-…` added, both status 0; 4 entries |
| Advertising starts | PASS, two sessions | Advertising set started with status 0; legacy, LE 1M, interval 250 ms, TX -7 dBm. Not confirmed on air by another device |
| Filtered scan starts | PASS, two sessions | System records one low-power scan filtered on the service UUID, 339 s in the first session, 0 results with no peer. Finding a peer is not verified |
| Foreground service | PASS | Allowed from the visible app; type `connectedDevice`; ongoing low-importance notification with a Stop action |
| Background, screen on | PASS, 45 s | Same process, service still foreground, scan ongoing, notification present |
| Natural-sleep arm | PASS (wake lock only) | No wake lock held |
| Wake-lock assisted arm | PASS (hold and release) | Partial wake lock `locked-test` held; released on Cancel and on Stop |
| In-app Stop | PASS, two sessions | Service and notification removed; scan, advertising and GATT server released; wake lock released; nothing restarted in 90 s |
| Crashes and errors | None seen | No fatal exception or ANR. App-process warnings were Compose lock-verification messages from the debug build |

The first Stop tap did not take effect. The device log shows another pointer already down on the app window when the injected tap arrived, and other touches around it. With no other touches, the next Stop worked, as did the one in the second session. The first attempt is recorded as **inconclusive**.

The service's adapter check runs every 2 s and Android logs a debug line each time. It is log noise only.

## Test matrix status

| Test | Status | Still needed |
|---|---|---|
| T01 | NOT RUN | Airplane mode with Bluetooth only, two-device exchange |
| T02 | INCONCLUSIVE, A only | Install on B and C |
| T03 | INCONCLUSIVE, A only | GATT client role, simultaneous roles with a peer, B and C |
| T04 | NOT RUN | Two devices |
| T05 | NOT RUN | Denial, revocation, Bluetooth off and recovery |
| T06 | NOT RUN | Disconnect and reconnect with a peer |
| T07-R, T07-E, T07-N | NOT RUN | Two devices, locked and unplugged |
| T08 | INCONCLUSIVE, in-app Stop only | Notification Stop and the peer losing the connection |

Not checked on this device: notification Stop, Bluetooth-off handling (M3), wake lock release at run completion or at its time limit, and anything with the screen off. The [open link risks](../../docs/RISKS_AND_OPEN_QUESTIONS.md) K16–K22 need a second device.
