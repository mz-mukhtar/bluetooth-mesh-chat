# Two-device smoke test of 0.4-5-prototype (2027-01-01)

- Date and time: 2027-01-01, device work about 03:12–04:12 local. The session was interrupted before it was finished.
- Agent/operator: Claude Code driving over ADB, owner present and also using both devices.
- Test IDs touched: T01, T02, T03, T04, T08, T18, T36 (smoke subsets except where stated).
- Commit: `main` at `cc8e7d1`, equal to `origin/main` by `git ls-remote`; no app source change after `529114c`.
- APK: existing debug build reused, `0.4-5-prototype`, version code 4, 31,358,187 bytes, SHA-256 `0e2e5897f2fa393b34acff7c52f98287985d1366f69a278f5e72b103471ad137`, no INTERNET, network-state or location permission.
- Consent: owner-authorized, synthetic fixtures only.
- Environment: physical. A: Samsung SM-T733, Android 14, API 34. B: Samsung SM-S938B, Android 17, API 37. No device C.

## Result summary

| Area | Result | Basis |
|---|---|---|
| Install and launch | PASS | Upgrade from `0.2-lab` for user 0 only, same signer, first-install time kept, installed hash equal on both, no crash. Tablet user 10 still without the app. |
| Screens and navigation | PARTIAL | Chats, Contacts, Settings, Diagnostics and theme selection open on both. Defects below. Large font, landscape and permission denial not run. |
| Direct transport (insecure lab) | PASS | See counts below. |
| Offline direct transport (T01) | PASS for the direct lab, owner review pending | Airplane mode, Wi-Fi disabled, no active network, Bluetooth on, before and after the transfers. |
| QR verification | PARTIAL | B pinned A and the fingerprint matched A's identity (compared in memory, before B's data was cleared). A pinning B was not confirmed. Cancel, self and invalid QR not confirmed. |
| Secure direct messaging | INCONCLUSIVE | No message reached Delivered. Cause not determined. |
| Queued delivery and recovery | NOT RUN | Only a Queued label was observed while stopped. |
| Persistence after app close | NOT RUN | |
| Background and locked reception | NOT RUN | |
| Stop controls | PARTIAL | In-app Stop only. Notification Stop not run. |

## Direct transport counts

Latency is the sender's link acknowledgment time.

| Run | Central | Direction | Sent / received / acknowledged | Duplicates | Latency ms (min / median / max) |
|---|---|---|---|---|---|
| ASCII, Unicode, 1 KiB, radios on | B | both | 1 / 1 / 1 each, 6 of 6 | 0 | 83–120 small, 402 and 444 for 1 KiB |
| 20 × 1 KiB, radios on | B | B→A | 20 / 20 / 20 | 0 | 407 / 463 / 496 |
| 20 × 1 KiB, radios on | B | A→B | 20 / 20 / 20 | 0 | 411 / 445 / 492 |
| Offline ASCII and Unicode | A | both | 4 / 4 / 4 | 0 | 68–96 |
| Offline 5 × 1 KiB | A | B→A | 5 / 5 / 5 | 0 | 424 / 446 / 459 |
| Offline 5 × 1 KiB | A | A→B | 5 / 5 / 5 | 0 | 417 / 424 / 451 |

Roles: central saw MTU 517, peripheral MTU 512, chunk 180 both ways. Each lab start closed one duplicate link once, then stayed Ready. No `wait_cccd` line or repeated reconnection appeared in the lab event logs. After Stop on one device the other showed no Ready peer within 5 s (B stopped) and 7 s (A stopped), including screen-read time.

The 20-per-direction runs meet the T04 threshold (at least 19 of 20 within 15 s, no duplicate) on the integrated build.

Bluetooth switched off when airplane mode was enabled on both devices and was re-enabled by command.

## Secure mode observations

- Identities of A and B were distinct.
- The owner verified A on B and sent `fixture-0001` before A had verified B. A logged `Rejected` for each of the three attempts read, and B never showed Delivered. This is the expected refusal of an unverified sender.
- A message retained on B showed `Queued`, not `Sending`, with the mesh stopped.
- At 03:40:31 the Android log on B recorded `clear data` for the app (`clearApplicationUserData`). No test script issued it. The owner reported deleting the earlier message. Clearing data removes B's identity, contacts and history and creates a new identity on next start.
- After that, B re-verified a contact and sent four messages. By about 03:50 it was connected to A, had sent each one or more times and had received no link acknowledgment or receipt. The owner reported "nothing is working".
- A's USB link dropped at 03:46. Whether A had saved B's new identity was never observed: A showed four empty slots at 03:41, and its camera was opened again at 03:43. The most likely cause is that A had not saved B's current identity. A transport or verification defect is not ruled out.

Next check: confirm on both devices that each contact fingerprint equals the other's identity, then send one fixture each way.

## Defects found

| ID | Severity | Finding | Reproduction and likely cause |
|---|---|---|---|
| U1 | Medium | The top title is drawn under the Android status bar on every screen, both devices. | Open the app. `MessengerScreen.kt:60` top bar has no status-bar inset while `MainActivity.kt:55` enables edge-to-edge. |
| U2 | Medium | Light theme on a dark-mode device leaves white status-bar icons on a light background. | Settings, Appearance, Light. System-bar appearance is not updated with the in-app theme. |
| U3 | Medium | A stuck message shows only `Queued`, with no reason (no peer, recipient has not verified the sender, retries used). The owner could not tell why messaging failed. | Send before the recipient has verified the sender. |
| U4 | Low | The intended teal colors are replaced by default Material colors. | `MessengerScreen.kt:57` applies `darkColorScheme()` / `lightColorScheme()` over `MainActivity.kt:66`. |
| U5 | Low | "Back to chats" on a conversation opened from Contacts returns to Contacts. | `MessengerScreen.kt:174` only clears the open contact. |
| U6 | Low | Tab icons are the letters C, C and S. | `MessengerScreen.kt:78`. |

## UI and UX review (requested by owner)

The owner wants a science-fiction, technical look that is also easy to use. The current build does not meet that: default Material components and colors, letter icons, no app identity, long explanatory paragraphs, message state as small text, no picture of nearby peers or link state, and a Diagnostics screen that reads as a raw log. The tablet uses the phone layout stretched to full width. No change was made.

Proposed direction, for owner approval before any work: a dark base with one cyan/teal accent, monospace only for technical values, real vector icons, a live peer/link view with role and signal, clear status chips (Queued with reason, Sent, Delivered), and correct insets in both themes with readable contrast.

## Limitations

- The owner used both devices during parts of the run, so contact and profile changes were not all controlled by the script.
- Log capture ended when each USB link dropped (A 03:46, B 04:12). Secure-mode event lines are in-app only and were read on screen.
- A's final state was not inspected: mesh services may still be running, and A may still be in airplane mode with Wi-Fi off. B had airplane mode off and Wi-Fi on at 03:49.
- Screenshots and logs stay outside the repository.
- Owner acceptance: pending. No Phase 1–5 gate is accepted by this run.

## Follow-up: secure messaging resolved (about 09:03–09:18, build 0.4-5)

Root cause of the inconclusive result, confirmed on both devices:

1. A had no saved contact (all four slots empty) and had logged no verification. It logged 28 rejections of B's messages. Refusing an unverified sender was the designed behavior. The Verify and save button appeared below the visible area, which is the likely reason it was missed.
2. Defect D1: B sent each of four old messages exactly 8 times and then never again, although each was still pending and showed Queued. `Router.attempt` stopped at a total of 8, and `messageState` shows Failed only when all 16 peer slots are spent.

B's identity had changed at the earlier data clear and A's had not. Device clocks agreed within 0.2 s.

After the owner saved B on A, one message each way was delivered. Then with both meshes restarted, relay off: 6 new messages per direction, 12 of 12 delivered, 0 rejected, 0 duplicates, queue to verified receipt 0–1 s. Each stage appeared in the logs: queued, sending, recipient inbox verified (signature, decryption, persistence), receipt sent, receipt verified, Delivered. The four old messages stayed undelivered, as D1 predicts.

## Follow-up: build 0.4-6-prototype (about 09:25–09:37)

The owner asked for one-sided messaging and a UI redesign (D35–D37) and approved installation. Source is uncommitted on branch `message-requests`. Host: 109 JVM tests passed, lint 0 errors and 6 warnings, APK signature unchanged, no INTERNET, network-state or location permission. Final APK SHA-256 `0a36e63f5e6bd10e764d7f651146dab00dad3a4fa4fc455ae4902c75eee561d1`, 31,679,879 bytes, installed hash equal on A and B.

| Check | Result |
|---|---|
| Upgrade keeps contacts and history | PASS |
| Four old stuck messages deliver after the D36 fix | PASS, outbox 0 |
| A removes B; B sends 11 | PASS: 10 delivered and shown on A as not in contacts, 11th held with "Offered, not accepted yet" |
| A saves B from the request after fingerprint match | PASS, held message delivered on the next retry, about a minute later |
| Conversation follows the newest message | FAIL on first 0.4-6 build, fixed, then PASS on both |
| U1 status bar overlap, U4 colors, U6 icons | Fixed, screenshots on both |
| U2 Light theme status icons | Fixed, screenshot on B |
| U3 reason under pending messages | Present; "not accepted" seen on device, other wordings host tested |
| U5 Back to chats | PASS on both |
| Crashes | none |

Limits: two devices only, direct links, radios on (airplane mode not repeated on this build). Ignore, the 8-sender limit, persistence of a request across app restart, and relayed delivery were not run on devices. Both meshes were stopped at the end. The tablet's Eye comfort filter tints its screenshots. No independent review of the new code. Owner acceptance pending.
