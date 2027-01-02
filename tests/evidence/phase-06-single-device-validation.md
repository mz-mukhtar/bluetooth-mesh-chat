# Test run P06-DEVICE-A

- Date: 2027-01-02, 16:25–17:00 local. Agent: Claude Code.
- Consent: owner authorized install and non-destructive testing on this one phone.
- Device: Samsung SM-S938B, Android 17, API 37, Android user 0. USB connected and powered throughout. No second device.
- Builds: upgraded from installed `0.5.0-alpha` (code 6) to `0.6.0-alpha` (code 7), first from `66c97c6`, then `82563e8` (SHA-256 `61ece49e504cec6daaebdefd86825e93bcf91b94e82d7066cffdf9009cd74fbc`). All screen tests ran on `82563e8`. `b019cc5` and later change routing limits and are **not installed**.
- Signer: installed and new APKs both `55c4af95…78453e`. In-place `adb install --user 0 -r`; no uninstall or data clear.

## Upgrade and migration — PASS

| Check | Before (0.5.0) | After (0.6.0) |
|---|---|---|
| Database schema / integrity | 2 / ok | 3 / ok |
| Identity keysets (`hpke`, `sign`, `storage`), SHA-256 of stored rows | recorded | byte-identical |
| History entries and their IDs | 71 | 71, same IDs |
| Contacts | 1 numbered slot | 1 identity record, slot emptied |
| First install time | 2026-12-31 23:45:27 | unchanged |

The contact shows as "Contact 1" because it had no saved name.

## Screens and persistence

| Test | Result |
|---|---|
| Chats, Contacts, contact details, own card, conversation, Mesh, Settings, New group, Public channels, channel information, Diagnostics, About | PASS: opened, no crash entries |
| Add-contact camera screen opens and closes | PASS. No code was scanned |
| Keyboard keeps the focused field visible | PASS |
| Light and dark themes (app setting, then restored to Light) | PASS |
| Switches read with their labels, at least 56 dp tall | PASS from the UI hierarchy. TalkBack not run |
| Temporary public channel: create, first-post warning, post, no stale error | PASS |
| Channel and post survive force-stop and relaunch | PASS |
| Leaving the channel removes it | PASS |
| Channel notifications off by default | PASS |
| Private group creation | NOT RUN: it would invite the real contact |
| Message requests, group and incoming-message screens | NOT RUN: need a second device |
| Rotation, large fonts | NOT RUN: device-wide settings |

## Bluetooth and service

| Test | Result |
|---|---|
| Foreground service with one persistent notification; "Looking for nearby devices", no peers | PASS |
| 12 Start/Stop cycles | PASS: service and notification gone after each Stop, no app wake lock |
| Advertising and GATT server after Stop | PASS: Bluetooth manager records show no ongoing advertisement or registration for the app |
| Stop from the notification | PASS |
| 60 s on the home screen, then return | PASS: service and notification stayed |
| BLE scanning results, linking, data transfer | NOT RUN: no peer |
| Locked screen, natural sleep, unplugged | NOT RUN |

## Resources (USB powered; not a battery measurement)

| State | PSS | Threads | Open files |
|---|---|---|---|
| Before first start | 147 MB | 26 | 176 |
| Running, cycle 1 / 6 / 12 | 148 / 159 / 162 MB | 27–28 | 177 |
| Stopped after cycle 1 / 6 / 12 | 147 / 147 / 148 MB | 27 | 176 |
| Running, 60 s in background | 73 MB | 28 | 131 |

No growth across cycles. No ANR or crash observed.

## Interruption

A phone call arrived while the script was driving the app, and three upward swipes landed on the call screen. One screenshot showed mute off and the keypad closed; it was deleted. The script now refuses input unless the app is in front.

## Left behind

- On the phone: `no_backup/pre060/`, a copy of the pre-upgrade encrypted database inside the app's private storage. Removal was blocked by the agent's safety check.
- Owner acceptance: pending.
