# Requirements and acceptance

M = mandatory MVP, R = research/validation objective, L = later and out of current scope. Stable IDs are intended for test and commit traceability.

| ID | Priority | Requirement / outcome | Verification |
|---|---|---|---|
| R01 | M | Application sends/receives using BLE when internet, Wi-Fi and cellular data are unavailable; no backend required. | T01, T04, T12 |
| R02 | M | A sends directly to reachable C without a relay; direct has priority. | T04, T09 |
| R03 | M | If no direct link, another installed, opted-in device B can forward to C. Sender and receiver don't need to be simultaneously in range of one another. | T10–T12 |
| R04 | M | Persist queued envelopes for future encounters; resume/retry within explicit limits; expire safely. | T12, T15, T16, T29 |
| R05 | M | Deduplicate identical immutable message IDs, suppress loops, bound hops, per-peer transfers and storage. | T13–T17 |
| R06 | M | Real private message payload can only be read by endpoints; integrity and authenticated sender identity; no plaintext fallback. | T18–T25 |
| R07 | M | QR contact exchange with pinned keys and explicit verification; no phone numbers or cloud directory; no auto-trust key replacement. | T18, T19, T22 |
| R08 | M | Relay and new peer discovery while app is in background and screens locked under supported conditions; foreground service, transparent user control. | T07, T26–T31 |
| R09 | M | Accurate queued, forwarding, delivered, expired/failed states; only validated recipient receipt means delivered. | T16, T21, T34 |
| R10 | M | Original accessible familiar messenger UI, contacts, text conversations, local history, settings. | T34–T38 |
| R11 | M | No hidden tracking or cloud backup of identities/messages; diagnostics local, sanitized, opt-in exports. | T23, T37, T42 |
| R12 | M | Defensive parsing, malformed input rejection, per-peer/rate/resource limits, no unauthenticated delivered ACK, no crash under malicious frames. | T14, T17, T20, T24, T25 |
| R13 | M | Android native Kotlin baseline; modular pure protocol logic and interchangeable transport port; same APK on 3 phones. | T02, T03, T39 |
| R14 | M | Permission denial, Bluetooth disabled/unsupported, user stop and system termination have understandable safe behavior; no bypass. | T05, T06, T30, T31 |
| R15 | R | Quantify delivery, delay, observed hops, RSSI, queue/airtime overhead proxy, battery, reconnection, reliability by scenario. | T32, T39–T47 |
| R16 | R | Design for growth: capped concurrency, bounded flooding, peer encounter reconciliation, backoff and simulator density/load cases; evaluate campus coverage empirically. | T13, T17, T39–T47 |
| R17 | M | User can explicitly turn mesh/relaying on/off; receipt/UI never suggests unavailable peers are reachable. | T05, T08, T31, T35 |
| R18 | L | Add dedicated optional relay hardware, including ESP32, or extra transport only after smartphone prototype. | Phase 8 separate gates |
| R19 | L | Media, iOS, internet and production distribution excluded from MVP. Groups and local public channels moved into scope for `0.6.0-alpha` by D41 (R24, R25). | Scope review |
| R20 | M | No app-install or public release without consent; no mandatory GPS/location tracking; no emergency guarantee. | Pilot approval, privacy review |

| R21 | M | Contacts are identified by cryptographic identity, capped at 256 (a raisable limit), with signed display names, local aliases, block/unblock and a migration that keeps identity, keys, history and queues. | T48–T52 |
| R22 | M | Local notifications only for newly authenticated and stored messages, without names or text by default; persistent unread and mute state; no push service. | T53–T55 |
| R23 | M | Network view and message inspector distinguish observed, peer-reported, stale and unknown information; topology sharing is opt-in and bounded. | T56–T59 |
| R24 | M | Private groups of at most 8 members (raisable) with owner-signed membership, per-recipient encryption and per-recipient delivery state. | T60–T64 |
| R25 | M | Local public and announcement channels: explicit join, signed and visibly public posts, bounded forwarding that never starves private traffic. | T65–T68 |

## Interpretation

- Direct delivery preference is a scheduling policy, not a requirement to wait indefinitely for a direct link. Choose a known ready direct link first; if unavailable or timeout, use eligible relays.
- Longer reach depends on actual paths among opted-in phones. There is no delivery guarantee without a connected or temporally connected path and unexpired capacity.
- Background operation covers normal supported lock/app-switch behavior after user enables mesh. Force stop, process death, battery policies, Bluetooth disable, revoked permissions or reboot may interrupt it. Clearly show state and restart only where OS/user permit.
- "Encrypted" does not mean anonymous. Routing/timing/link metadata may remain visible; explain this to users. Phase 1/2 synthetic traffic is not private messaging.
