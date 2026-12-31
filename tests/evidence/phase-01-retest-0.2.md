# Test run P1-RETEST-20270101

- Date/time/timezone: 2027-01-01 00:37–01:13, Africa/Addis_Ababa (UTC+03).
- Agent/operator: Claude Code over ADB. No owner sends.
- Phase / test IDs: P1 screen-on regression of the transport corrections; T04, partial T02, T03, T06, T08.
- Commit/build: debug `0.2-lab` from the corrections on top of `681e23d` (uncommitted at run time). APK SHA-256 `fc9030b18c0ff70d99fe7d822a7fc67727115444b3d5e6cb788996fdee813fe7`, matched on both devices.
- Test consent/authorization: yes, install and controlling the lab app on both devices. No device setting was changed.
- Devices: **A** Samsung `SM-T733`, Android 14, API 34. **B** Samsung `SM-S938B`, Android 17, API 37.
- Radios: Bluetooth on, Wi-Fi on, mobile data on for B. Screens on and unlocked, within USB cable reach.
- Interruptions: B left the lab screen for 70 s at 00:43 and 5 s at 01:04; the script waited. No transfer was lost.
- Owner acceptance: pending.

## Results

| Step | Check | Result |
|---|---|---|
| 1 | Clean discovery | PASS. Ready within about 9 s, one peer each, `chunk 180`, no `wait_cccd`; one switch to the preferred link |
| 2 | 20 × 1 KiB each way, B central | PASS. 40/40 received and acknowledged, no repeats, no `status 4` |
| 3 | Stability, 330 s, 1 KiB every 30 s | PASS. 11/11; no disconnect; one duplicate close per device, about 9 min after start |
| 4 | Stop A (peripheral) | PASS. B dropped the peer in the same second through `Peer GATT service changed` |
| 5 | Start A again | PASS. Ready within about 9 s, one card each, 1 KiB each way |
| 6 | Stop B (central), start again | PASS. A dropped the peer about 4 s later; reconnect and 1 KiB each way |
| 7 | 20 × 1 KiB each way, A central | PASS. 40/40 received and acknowledged; no fault of any kind |
| 7a | Stop B (peripheral) while A central | PASS. A dropped the peer in the same second through `Peer GATT service changed` |
| — | 20 small fixtures each way (10 ASCII, 10 Unicode), B central | PASS. 40/40 |

Acknowledgment latency (sender's clock, ms, min / median / max):

| Set | A → B | B → A |
|---|---|---|
| 1 KiB, B central | 416 / 440 / 494 | 421 / 464 / 514 |
| 1 KiB, A central | 411 / 443 / 475 | 410 / 459 / 491 |
| Small, B central | 68 / 75 / 90 | 42 / 90 / 130 |

1 KiB takes about twice as long as in `0.1-lab` (7 chunks in place of 3).

No fatal exception or ANR on either device.

## Test matrix status

| Test | Status | Still needed |
|---|---|---|
| T01 | NOT RUN | Airplane mode with Bluetooth only |
| T02 | INCONCLUSIVE | Device C |
| T03 | INCONCLUSIVE | Device C. A and B each worked as central and peripheral |
| T04 | PASS on A/B | Owner acceptance; offline condition is T01 |
| T05 | NOT RUN | Denial, revocation, Bluetooth off and on |
| T06 | INCONCLUSIVE | Out-of-range disconnect. Stop and restart reconnection passed |
| T07 | NOT RUN | All three locked-screen cases |
| T08 | INCONCLUSIVE | Stop from the notification |
