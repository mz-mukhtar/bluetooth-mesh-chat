# Phase 1 independent review

- Date: 2026-12-31.
- Reviewer: Claude Code, separate from the Codex implementation.
- Reviewed state: the uncommitted Phase 1 working tree on top of `1e896ba`. Line numbers below refer to that state, which is preserved in the Phase 1 checkpoint commit.
- This is the report as delivered. Later dispositions are in [the corrective run record](phase-01-corrective.md).

**Recommendation:** ready for an exploratory screen-on smoke test on two phones, but not for the T07/T08 acceptance runs. Fix H3, H4 and M1 first, and use the smoke test to settle H1 and H2.

I found no Critical issues. "Verified" below means confirmed by reading the code, and "Potential" means it depends on Android or phone behaviour that hasn't been observed. No finding was reproduced on a device.

## Automated results

Reviewed: the uncommitted working tree on top of `1e896ba`, built from a scratch copy.

| Check | Result |
|---|---|
| `assembleDebug`, `mesh-core:test`, `lintDebug` (offline, all tasks rerun) | Pass |
| JVM tests | 8/8 pass |
| `app:testDebugUnitTest` | No test sources |
| Lint | 0 errors, 1 warning (old target SDK). The evidence record lists 2; an offline run may not report the dependency warning |
| APK permissions | No `INTERNET` or location; service not exported, type `connectedDevice` |
| `check_repository.py`, `git diff --check` | Pass (Phase 0 documentation consistency only) |

The first build attempts failed because dependencies weren't cached and downloads timed out. The passing run used a copy of the earlier isolated cache in `/tmp/mesh-phase1-gradle`. I didn't use ADB or change the repository.

In the findings, `BleTransport.kt` is under `app/src/main/kotlin/org/offlinemesh/chat/ble/`, and `LabService.kt` is one level up.

## High

**H1. Outgoing connections may create phantom incoming links (Potential).** `BleTransport.kt:362-370`
- **Cause:** Every server-side `STATE_CONNECTED` becomes a peripheral link. I believe Android also sends this callback for connections your own app opens as central, and possibly for unrelated LE devices. The documentation only describes remote connections, and my search didn't settle it.
- **Effect if so:** Each central connection gets a second link that times out after 12 s. It logs "Timed out in wait_cccd", occupies one of the 4 slots, and calls `cancelConnection` on the working peer (line 222).
- **Fix:** Admit a peripheral link only at its first CCCD write, and don't count or cancel unsubscribed connections.
- **Tests:** T03, T04, T06.

**H2. Stop may leave the other phone showing "Ready" (Potential).** `BleTransport.kt:154-167, 222`
- **Verified part:** An idle ready link never expires. There is no heartbeat and no `onServiceChanged` handler, so detection relies entirely on Android's disconnect callback.
- **Potential part:** `cancelConnection` and server close may not drop a connection the remote phone initiated. A restarted peer could then be rejected as a duplicate or fail its handshake.
- **Fix:** Add a bounded liveness check or an explicit disconnect signal, and handle service changes.
- **Tests:** T06, T08; R17.

**H3. The locked test can produce no sends on a sleeping phone (mechanism Verified, occurrence Potential).** `LabService.kt:135, 146-155`
- **Cause:** `Handler.postDelayed` doesn't advance during CPU sleep, while lateness is measured with `elapsedRealtime`. Slots can be logged "missed", or "skipped" once you wake the phone.
- **Effect:** T07 could fail because of the test timer even if BLE works. A phone on USB power may hide this.
- **Known limit:** D19 mentions sleep, but not that it can invalidate the run.
- **Options:** Send from an unlocked peer to the locked phone, which covers receiving only. For locked sending, choose between an alarm and a time-limited wakelock. A wakelock changes what you are measuring, so record that decision.

**H4. The locked test doesn't survive a reconnect (Verified).** `LabService.kt:142-149`
- **Cause:** `run.peer` holds a temporary link handle and is never rebound.
- **Effect:** After any disconnect or duplicate-link replacement, all remaining slots are skipped, even though the same peer is ready again.
- **Fix:** Bind the run to the peer's session UUID.
- **Tests:** T06, T07.

## Medium

| ID | Status | Finding | Suggested fix |
|---|---|---|---|
| **M1** | Verified path | `LabService.kt:65-77`: after `startForegroundService`, the blocker and exception paths call `stopSelf` without `startForeground`. Android normally crashes the app for this. The trigger window is narrow, such as Bluetooth turning off just after Enable (T05, R14). | Enter the foreground before stopping, and handle the case where that call itself is refused. |
| **M2** | Potential | `BleTransport.kt:268-276, 321-325`: duplicates are recognised only after HELLO. If a peer advertises under a different address from the one it connects with, it can be redialled and dropped about every 30 s. | Remember that the peer behind an address is already linked, with a long cooldown. |
| **M3** | Verified gap | `BleTransport.kt:104`: Bluetooth state is only polled, with no state broadcast receiver. A quick off/on while asleep could leave a dead radio shown as active. | Register for adapter state changes. |
| **M4** | Potential | `BleTransport.kt:187-210`: GATT responses are posted to the main thread with no wake guarantee. Suspension could delay them past protocol timeouts, and the watchdog may drop links right after wake. | Measure in T07. Consider responding directly on the callback thread. |
| **M5** | Potential | `BleTransport.kt:355`: the scan starts once and is never refreshed. Some Android versions downgrade long-running scans, which would affect new discovery late in a 10–15 min lock run. | Record discovery time against scan age before changing anything. |
| **M6** | Verified | Test coverage is thin where the risk is. There are no app tests, so the link state machine, duplicate replacement, backoff, operation queue and service are untested. The duplicate test only checks `preferredRole`. | Move the link state logic behind a pure interface and test it. |

Missing `mesh-core` cases for M6:
- HELLO rejection (self, repeated, wrong size or capabilities) and data before HELLO.
- The 8-acknowledgment cap, the 24-per-10-s rate limit and eviction after 256 ledger entries.
- Skipped or reused transfer IDs, count mismatch and oversized totals.
- The 30 s acceptance timeout and transfers at MTU 185 and 517.

## Low

- **L1 (Verified):** `BleTransport.kt:298-304` always serves the first incoming link first. With several, a busy one can push others past the 30 s acceptance timeout.
- **L2 (Potential):** `BleTransport.kt:452`: if `requestMtu` returns true but no callback arrives, the link times out instead of continuing at MTU 23.
- **L3 (Verified):** Events are memory-only, capped at 240, cleared on restart and not exportable. A killed process loses your evidence, so capture the screen after each run.
- **L4 (Verified):** The UI shows scanner and advertiser availability but no GATT server or client status, which T03 asks you to record.
- **L5 (Verified):** After a failure the status just says "Stopped"; the reason is only in the event list at the bottom.
- **L6 (Verified):** Only `SecurityException` and `IllegalStateException` are caught. An internal `check()` failure would be misreported as "Bluetooth is no longer available".
- **L7 (Verified):** There's no Gradle dependency verification or lockfile, although the security design lists that control.
- **L8 (Verified):** Phase 1 is uncommitted, so `prompts/REVIEW.md`'s committed-diff review and T02's clean-clone check can't be met yet.

## What looks sound
- **Offline design:** no network permission or runtime network dependency, and backup is excluded.
- **Parsing:** frame and reassembly parsing is bounded, and I found no crash path from malformed input.
- **Transfers:** one chunk operation runs at a time, using the negotiated MTU. GATT writes and link acceptance are kept separate.
- **Compatibility and cleanup:** both pre- and post-API 33 calls are handled, and client GATT objects are closed on drop.
- **Scope:** I saw no Phase 2 routing or real user input.

## What to watch in the smoke test
1. Connect A and B and wait 30 s. A "wait_cccd" timeout confirms H1.
2. Stop A, then watch whether B drops the peer (H2). Restart A and check that they reconnect.
3. Leave both linked for 2–3 minutes and look for repeated "Closed duplicate link" (M2).
4. Send all three fixtures in both directions and note the MTU on each side.

Passing this wouldn't count as T01–T08 evidence unless you record it that way, and the phase gate is still your decision.

Sources consulted for H1 and H2, neither of which they confirm: [BluetoothGattServerCallback reference](https://developer.android.com/reference/android/bluetooth/BluetoothGattServerCallback.html), [Nordic DevZone on unreliable disconnects](https://devzone.nordicsemi.com/f/nordic-q-a/24404/android-how-to-disconnect-connection-gracefully).
