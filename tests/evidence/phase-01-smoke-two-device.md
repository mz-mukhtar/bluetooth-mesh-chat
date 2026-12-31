# Test run P1-SMOKE-20261231

- Date/time/timezone: 2026-12-31 23:45 to 2027-01-01 00:24, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Claude Code over ADB. The owner granted permissions, started the first lab on B, and tapped four sends.
- Phase / test IDs: P1 screen-on smoke run; partial T02, T03, T04, T06, T08.
- Commit/build: debug `0.1-lab` from `2753cb0` source, APK SHA-256 `90b8804c119d7bac953b6458c236fca7420a7ece4bba0839eb21a13e9f8fcdc6`, matched on both devices.
- Test consent/authorization: yes. The owner approved controlling the lab app on both devices. Airplane mode, Bluetooth toggling and keep-awake were not approved and no device setting was changed.
- Environment: physical, two devices within USB cable reach.
- Devices: **A** Samsung `SM-T733` tablet, Android 14, API 34. **B** Samsung `SM-S938B` phone, Android 17, API 37.
- Radios: Bluetooth on; Wi-Fi on; mobile data on for B; airplane mode off.
- Interruptions: B showed a call screen and left the lab app briefly; the service kept running. B's screen timed out and locked at about 00:19:30, after which B was not operated.
- Owner acceptance: pending.

## Results

| Check | Result |
|---|---|
| Automatic discovery | PASS. Both Ready about 3 s after the second lab started |
| Negotiated MTU | Central callback 517, peripheral callback 512, on every connection and on both devices in the matching role |
| A → B, all kinds (A peripheral) | PASS, 20/20 received and acknowledged: 6 ASCII, 6 Unicode, 8 of 1 KiB |
| B → A, ASCII and Unicode (B central) | PASS, 23/23 received and acknowledged (20 by the agent, 3 by the owner) |
| B → A, 1 KiB (B central) | **FAIL, 0/4** (1 by the owner, 3 controlled). B logged `GATT chunk operation failed (status 4)` and the link dropped |
| Stability | PASS. One link stayed Ready from 23:54:46 to 00:08:43 under mostly small traffic |
| Reconnect after a failed transfer | Ready again in about 5–20 s |

Acknowledgment latency (sender's clock, ms, min / median / max):

| Direction | ASCII | Unicode | 1 KiB |
|---|---|---|---|
| A → B | 73 / 91 / 104 | 71 / 79 / 89 | 172 / 196 / 250 |
| B → A | 44 / 86 / 92 | 42 / 79 / 93 | no success |

## Stop and restart

| Action | Observed |
|---|---|
| Stop on B (central side), 00:13:35 | A logged the disconnect about 3 s later |
| Start B again | Ready on both within about 9 s, including screen-read time |
| Stop on A (peripheral side), 00:17:50 | **FAIL.** B still showed the peer Ready 79 s later. B's Android delivered `onServiceChanged` at 00:17:51, which the app ignores; no disconnect callback arrived |
| Start A again, 00:19:20 | Ready seen on both, roles swapped (A central). Whether B's stale entry disappeared was not verified |
| Stop on A, 00:23:11 | A's service and notification removed |

`onServiceChanged` fired on B only at A's three stop or start times.

## Review risks

- **H1 confirmed.** Android's GATT server callback reported connections the same device had opened as client (B at 23:51:53.704, 1 ms after the client callback). The app created extra peripheral links, logged `Timed out in wait_cccd` on both devices and cancelled connections.
- **M2 confirmed.** The peripheral side kept seeing the central's advertisement under an address unlike the connection address, redialled it, and closed the duplicate: 27 closes in A's first session, 20 on B by about 00:02.
- **H2 confirmed** for a peripheral-side Stop (above).

## Test matrix status

| Test | Status | Note |
|---|---|---|
| T01 | NOT RUN | Wi-Fi and data were on |
| T02 | INCONCLUSIVE | Installed on A and B; C pending |
| T03 | INCONCLUSIVE | A and B each scanned, advertised, served and connected as central; C pending |
| T04 | FAIL | 1 KiB from the central fails |
| T06 | FAIL | Stale Ready after peripheral-side Stop |
| T08 | FAIL (partial) | Local cleanup works; the other device keeps the link. Notification Stop not run |

Not run: B's events after A's restart, background and return, notification Stop, Bluetooth off and on, airplane mode, out-of-range disconnect, and every T07 case. No fatal exception or ANR appeared on either device.

## Addendum, read before reinstalling

B's event list, read at about 00:36 on 2027-01-01, showed that the stale entry
from A's stopped session (00:17:50) stayed until a 1 KiB send to it failed with
`status 4` at about 00:32. It therefore lasted about 14 minutes.
