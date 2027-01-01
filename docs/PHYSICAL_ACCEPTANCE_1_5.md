# Deferred physical acceptance, Phases 1–5

Status on 2027-01-01 is deferred to a later owner-authorized acceptance session. Device C has now been installed with the corrected `0.5.0-alpha` code-6 APK (SHA-256 `91378056f1169fc4629d46ab9be240a01b8c042bf853e2c70b07579b00d31c0b`); A and B were installed with the earlier pre-review candidate and were disconnected when the corrected build was made. Upgrade A and B to the exact same corrected APK before a future cross-device run. The [field guide](FIELD_TEST_GUIDE.md) supplies setup, lock classifications and sanitized evidence rules. Use synthetic or non-sensitive controlled content only. For every row, record device model/API, permissions, battery and radio state, exact attempts, timestamps, failures and observed events in the [evidence template](../tests/evidence/TEMPLATE.md). The earlier [two-device smoke run](../tests/evidence/phase-45-two-device-smoke.md) covered parts of a few rows on older builds; the [Phase 5.1 install check](../tests/evidence/phase-51-host.md) is not an acceptance run. Neither completes a phase gate.

Earlier `0.2-lab` A/B screen-on results remain evidence for that specific build. T04 passed on A/B, while T02, T03, T06 and T08 were partial. Repeat them on the integrated build to check regression. Host simulations for T09–T25 and T26–T38 do not establish radio or UI acceptance.

Approximate durations assume peers are already charged and the three-phone topology can be arranged. Physical isolation must be verified through link events. Failure to isolate A and C makes a forced-relay run inconclusive.

| Order and ID | Devices and preconditions | Acceptance and controls | Evidence and duration | Current status |
|---|---|---|---|---|
| A · T01 | 2, airplane mode, only Bluetooth on | Exchange exact fixtures both ways with no runtime network permission | Paired link events and APK permissions, 15 min | Integrated direct lab PASS on A/B, owner review pending; secure mode offline not shown |
| A · T02 | 3, same APK, API 31+ | Install and launch on each, build/test/lint already host passed | Build hash, per-device API and launch state, 20 min | INCONCLUSIVE, integrated build launches on A/B, C pending |
| A · T03 | 3, mesh enabled in turn | Each phone scans, advertises, serves and connects; record unsupported combinations | Role/MTU/link events, 30 min | INCONCLUSIVE, both BLE roles shown on A/B integrated build, C pending |
| A · T04 | 2, direct Ready, C stopped | 20 numbered fixtures each direction, at least 19/20 within 15 s and no duplicate or incorrect payload | Sender/receiver events and counts, 30 min | Integrated A/B regression PASS (20/20 each way), owner review pending |
| B · T05 | 2, owner-controlled permissions and Bluetooth | Denial, revocation and Bluetooth off stop safely; explicit recovery works | UI and service events for each state, 25 min | NOT RUN |
| B · T06 | 2, move peer out/in range | Link loss releases resources; reconnection and transfer work without stale Ready | Link/drop/retry events, 25 min | INCONCLUSIVE on old build, range loss pending |
| B · T08 | 2, visible service | App Stop and notification Stop end scan, advert, GATT and notification; no automatic return | Both devices’ events, 15 min | INCONCLUSIVE, integrated app Stop passed on A/B, notification Stop pending |
| C · T18 | 2, first unlock, secure mode | Distinct stable identities, mutual QR pins, matching full fingerprint, encrypted fixture round trip | Redacted screenshots and events, 25 min | INCONCLUSIVE, distinct identities and one-way pin only, encrypted round trip not achieved |
| C · T19 | 2, disposable slot | Wrong, malformed, self and changed keys fail or require explicit re-verification | Pin states before/after, 20 min | NOT RUN |
| C · T20 | 2, controlled test harness | All tampered header/body/signature and unsupported modes rejected | Rejection counts, 30 min | NOT RUN |
| C · T21 | 2, sender/recipient | Forged, wrong digest and replayed receipts never mark Delivered; genuine receipt does once | State transitions and receipts, 25 min | NOT RUN |
| C · T22 | 2, authorized restart | Key and pin fingerprints survive; disposable key-loss state fails closed | Fingerprint comparison and error state, 25 min | NOT RUN |
| C · T23 | 3, A/C verified, B unpinned | B forwards opaque envelope and cannot decrypt it; protected storage/logs contain no plaintext | Authorized redacted B inspection, 45 min | NOT RUN |
| C · T24 | 2, test harness | Parser and crypto negatives reject 100% without crash | Input count and rejection log, 30 min | NOT RUN |
| C · T25 | 3, same build | Independent security review plus device storage and dependency inspection before private use | Review record and issues, 45 min | Host source review complete, device portion NOT RUN |
| D · T09 | 3, all direct-ready, A/C pinned | A→C uses one link with B present and absent | Actual hop events and recipient receipt, 20 min | NOT RUN |
| D · T10 | 3, A/C link absent, B relay on | 20 unique A→C and 20 reverse, at least 19/20 within 30 s, zero duplicate delivery; B-off control stays queued | Isolation proof and path events, 60 min | NOT RUN |
| D · T11 | 3, direct path interrupted | B fallback eventually delivers once; no early Delivered | Link loss, B path and receipt, 25 min | NOT RUN |
| D · T13 | 3, cyclic encounters | Traffic quiesces within configured caps; duplicate and conflict rejected | IDs hashed locally, frame counts, 25 min | Host simulation only, physical NOT RUN |
| D · T14 | 2, malformed test input | Reject invalid frames, no crash or false acceptance | Rejection counts and service state, 20 min | Host parser tests only, physical NOT RUN |
| D · T16 | 3, C disabled then enabled | B link commit never marks Delivered; validated C receipt does | A status before and after C, 20 min | NOT RUN |
| D · T17 | 3, bounded load fixtures | Queue, rate, retry and peer limits hold without false commit | Counts and resource state, 30 min | Host tests only, physical NOT RUN |
| E · T12 | 3, A/B then B/C separate encounters | Ten queued fixtures commit and confirm 10/10 after B carries them; return receipt path recorded | Queue, hop and wait times, 50 min | NOT RUN |
| E · T15 | 3, no path or expired test item | No delivery after expiry or reboot; no false success | Expiry events and post-restart state, 30 min plus lifetime | Host tests only, physical NOT RUN |
| F · T07-R | 2, unlocked first, receiver locked and unplugged | At least five manual receptions each direction, no communication failure | Lock label and counts, 25 min | NOT RUN |
| F · T07-E | 2, Ready then both locked, natural sleep | At least five valid slots each way, all successful; separate scheduling misses | Slot labels and CPU sleep time, 35 min | NOT RUN |
| F · T07-N | 2, new peer arrives while locked, natural sleep | Discovery while locked and five valid successful transfers each way | Service-seen/Ready and slot events, 40 min | NOT RUN |
| G · T26 | 3, B locked on existing links | A→B→C encrypted fixture and return receipt, with B screen off | Link/hop/lock evidence, 30 min | NOT RUN |
| G · T27 | 3, B locked before new C appears | B discovers and forwards through newly Ready C while locked | Discovery and hop events, 35 min | NOT RUN |
| G · T28 | 3, app switched, then power modes separately | Repeat transfers under normal sleep, Doze and saver; classify each condition | Per-mode attempts and delays, 60 min | NOT RUN |
| G · T29 | 3, authorized interruption and resume | Outbox, relay, inbox, pins and receipts restore without duplicate; owner explicitly restarts | Before/after state and events, 40 min | NOT RUN |
| G · T30 | 2, owner-authorized stop/revoke/reboot cases | No bypass after force-stop, permissions or Bluetooth off; first unlock required | Visible behavior and user restart, 40 min | NOT RUN |
| G · T31 | 2, explicit Stop and relay off | No hidden restart or relaying until the user starts it | Notification, link and UI state, 25 min | NOT RUN |
| G · T33 | 3, repeated range loss | Recovery within configured attempts, no crash or false Delivered | Reconnect timing and failures, 45 min | NOT RUN |
| H · T32 | 2 or 3, matched baseline and mesh load | Record battery, thermal and CPU observations for 30 min smoke and target 2 h; no inferred battery claim | Workload, power settings and samples, 3–5 h | NOT RUN |
| I · T34 | 2, verified contacts and synthetic history | Queued, Sending, Forwarded, Delivered, Expired and Failed labels match authoritative journal; restart has no duplicate | UI plus storage state, 35 min | NOT RUN |
| I · T35 | 3, fresh onboarding and contacts | Permissions, QR pins, composer fixture, relay toggle, Stop and diagnostics usable | Screens and action outcomes, 40 min | NOT RUN |
| I · T36 | 2, phone and tablet, light/dark, large font | Empty, error and offline states, labels and touch targets remain readable | Accessible screen recordings or sanitized notes, 45 min | PARTIAL smoke only, status-bar defects found, large font not run |
| I · T37 | 2, lock notification and confirmed clear | No private notification text; cleared local history, identity and replay state retained | Before/after protected state, 30 min | NOT RUN |
| I · T38 | 3, integrated build | Repeat direct, relay, secure and background controls without regression | Cross-phase result ledger, 60 min | NOT RUN |

Run the existing [Phase 1 procedure](FIELD_TEST_GUIDE.md#phase-1-phone-procedure) and [combined secure procedure](FIELD_TEST_GUIDE.md#combined-03-secure-lab-phone-acceptance) for full steps. Record individual runs and owner decisions by test ID. Do not upgrade a simulated PASS to a physical PASS.
