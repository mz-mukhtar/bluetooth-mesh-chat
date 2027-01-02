# Risks and open questions

Phase 4 host work keeps K01, K19–K22, K25 and K28 open. Screen-off discovery, Doze timing, OEM restrictions, battery impact, abrupt process death and real GATT reconnection require physical evidence. A five-second idle actor wakeup reduces ordinary checks but its actual energy effect has not been measured.

Phase 5 risks remain open. The four-slot contact model limited this prototype to four verified contacts (replaced in 0.6.0-alpha, D43). Archived local history is bounded to 256 items and older items leave the device when the cap is reached. Room is not used; the existing transactional SQLite journal was extended through a versioned migration. The application UI, camera scan, large-font layout, rotation, tablet behavior and Android Keystore recovery require device inspection. The current build permits only fixed synthetic traffic through the secure service. K07 and K29 remain relevant because static recipient keys expose captured old ciphertext after compromise and routing metadata is visible.

The independent Phase 4–5 source review found six state and persistence issues, corrected in the review checkpoint. Offline contact/history controls and protected Keystore access still need phone validation; host SQLite and Vault tests do not establish Android permission-denied behavior. Failure during an active SQLite write stops the secure actor, but disk-full and key-invalidation recovery need physical inspection. The corrected normal UI distinguishes the insecure direct lab from encrypted mesh; visual and accessibility inspection is pending.

Phase 1 status: open unless noted. Impact estimates are engineering judgment, not measured performance.

| ID | Risk / uncertainty | Impact | Response or decision | Gate |
|---|---|---|---|---|
| K01 | Android locks/OEM restrictions stop discovery, advertising or service | Critical | Filter scan and user-start FGS; T07 early; repeated T26–31 and document unsupported scenarios. Do not bypass force-stop. | P1/P4 |
| K02 | Some phones can't advertise/GATT serve concurrently with scanning | High | Inventory each device; test roles; bounded scheduler, use compatible device or owner-approved fallback. | P1 |
| K03 | Incompatible Android version or SDK/toolchain | High | Audit local tools and three phones first, confirm API31 minimum or decide backward support; pin verified versions. | P1 |
| K04 | Dense campus BLE contention, battery drain, low MTU, many links | High | Measure, cap and tune; compare simulator regimes and baseline, do not promise scale. | P2/P4/P6/P7 |
| K05 | No temporal contact path, participants turn relay off | High | Persistent queue, finite expiry, clear state, optional voluntary stationary phone relay, no emergency promise. | P2/P7 |
| K06 | Replay/flood/corrupted frames or keys, forged receipts | Critical | Bounded parser/stores/ledger, verified signed receipts, crypto review; negative tests. | P2/P3 |
| K07 | Static recipient key later compromised, metadata visible | High | Explicit security limitation, key wrapping, no plaintext at relay; evaluate ratchet/prekeys separately. | P3 |
| K08 | Incorrect crypto implementation, library API or license | Critical | Use maintained library, verify Android compatibility, audit dependencies and canonical fixtures; independent review. | P3 |
| K09 | Misleading physical relay proof (A and C actually connect) | High | Verify absent A-C BLE link with scans/connection diagnostics, physical isolation and relay-off control; block inconclusive runs. | P2/P7 |
| K10 | Clock skew/reboot impacts expiry or latency estimates | Medium | Conservative expiry, monotonic local measurements, synchronize test clocks/manual reference and report skew. | P2/P6 |
| K11 | Log privacy, QR injection, unwanted device access | High | Redacted event contract, opt-in consent, strict parsing, no private logs/ADB identifiers in repo. | P3/P6 |
| K12 | Project scope expands faster than evidence | High | Phase gates, external consent before pilot, owner ADR approval, agent handoffs. | All |
| K13 | App killed/force-stopped/before unlock after reboot | High | Persist queue; user-controlled recovery; do not claim uninterrupted delivery; T30. | P4 |
| K14 | Relay ledger suppresses alternate path or consumes all capacity | Medium | Exact duplicate+digest, bounded per-peer ledger, alternate peer eligibility; test better-hop duplicates and churn; tune on evidence. | P2 |
| K15 | Future dedicated ESP32 relay interoperability | Medium | Stable versioned protocol and portable canonical bytes; no early hardware commitment. | P8 |
| K16 | H1 confirmed on two devices: a device's own outgoing connections appeared at its GATT server and became phantom links | High | Corrected (D24). No `wait_cccd` in the 2027-01-01 retest. Recheck under lock. | P1 |
| K17 | H2 confirmed: after a peripheral-side Stop the central stayed Ready, having received only a service change | High | Corrected (D26). Passed Stop from both sides with each device as central. Still open: a phone that delivers no service change, and a peripheral-side error drop whose disconnect does not reach the central until its next write. | P1 |
| K18 | M2 confirmed: the peripheral side redialled a linked central under its advertising address every 30–40 s | Medium | Corrected (D25). Retest showed single duplicate closes about 9 min apart, no churn. | P1 |
| K19 | CPU suspension may delay GATT responses posted to the main thread or cause false timeouts on wake (M4) | Medium | Compare natural-sleep receive timings and errors in T07. | P1/P4 |
| K20 | A scan started once may be downgraded after running a long time (M5) | Medium | Record new-discovery delay against time since lab start. | P1/P4 |
| K21 | Natural-sleep slots rely on an ordinary timer and may never run on a suspended sender, leaving locked sending in T07-E/N inconclusive | High | Record misses as scheduling, not Bluetooth. If cases stay inconclusive, the owner decides whether to authorize a wake-up trigger such as an alarm. | P1 |
| K22 | CPU sleep time is recorded only for an armed run, so T07-R cannot show that the receiver suspended | Medium | State this in T07-R results. A receive-side sleep measurement would need an authorized code change. | P1 |
| K23 | 1 KiB from the central failed 4 of 4: MTU 517 reported by the client, 512 by the server. That the real ATT MTU is 512 is the leading explanation, not proven; a server-side limit on 512-byte values would look the same | High | Corrected (D23). At 180 bytes all 1 KiB sends passed with each device as central. The true limit is still unknown. | P1 |
| K24 | A GATT service change caused by another app on the peer would also drop the link | Low | Seen only at lab stop and start so far. Count unexplained `Peer GATT service changed` lines. | P1/P4 |

## Remaining review findings (low priority)

Proposed phases; the owner decides. None is fixed yet.

| Review ID | Finding | Proposed resolution |
|---|---|---|
| L1 | Indications always serve the first incoming link first | P2, with the multi-peer scheduler |
| L2 | No fallback if `requestMtu` gets no callback (the link layer handles a missing report; the adapter's setup step still waits) | Watch in the P1 phone session; fix then if seen, otherwise P4 |
| L3 | Events are memory-only, capped and not exportable | P6 (T42); until then capture the screen after each run |
| L4 | No GATT server/client status line | For T03 record the role shown on each ready link; UI line in P5/P6 |
| L5 | Stop reason appears only in the event list | P5 status UX |
| L6 | Unexpected radio exceptions are uncaught or mislabelled | P4 reliability |
| L7 | No Gradle dependency verification or lockfile | P3 dependency review (T25) |

Technical debt: `BleTransport` and the Android parts of `LabService` have no automated tests, and the adapter's link state machine and backoff are not behind a pure interface. Revisit before Phase 2 adds scheduling to them.

## Owner confirmations

1. Owner accepted Phase 0 and authorized Phase 1 on 2026-12-31. The product name and owned package namespace remain open.
2. Owner confirmed A/B/C run Android 12 or later. Minimum API 31 is pinned. Device A is a Samsung SM-T733 tablet on API 34 and B a Samsung SM-S938B phone on API 37; both scanned, advertised, served and connected. C is pending.
3. Confirm whether initial target is internal research/debug APK only; baseline assumes yes, no store or public distribution.
4. Confirm/review proposed HPKE + signature MVP security approach and no forward secrecy before P3 implementation; no real messages before that gate.
5. Confirm trial participation, local rules/authorization and test locations before campus trial, and realistic delivery latency/power targets after initial measurements. No user location is required for development.
6. Confirm later if dedicated relays, group/public channels, or further platform support are desired.
7. Resolved 2026-12-31 (D22): natural-sleep runs are the primary T07 evidence and wake-lock assisted runs are supplementary.
8. Confirm or change the proposed T07 rule that any communication failure fails a case. The test plan sets no ratio for the lock run.

Phase 1 device evidence is partial: Device A alone started scanning, advertising
and a GATT server together. K01 and K02 still need two-device data on
filtered scan, indications, reconnection and both GATT roles under lock. The
five-slot lock test uses an ordinary foreground service timer. Device sleep or
OEM restrictions may delay callbacks and produce missed slots. Temporary BLE
address or claimed session rotation can consume admission capacity. Local caps
bound state and attempt frequency even when identity changes. Record failures
under T03–T08 before owner gate review.

## Sprint risks

- K25 • Host restart tests reopen encoded records. SQLite disk failure, process interruption, concurrent BLE roles, wall-clock changes during shutdown and locked recovery need device evidence.
- K26 • Claimed routing hints and hop fields permit misdirection or suppression. Queue saturation and repeated contact churn can deny service. Rate buckets reset on service recreation. Exact ledgers, bounded attempts and expiry limit honest-node work.

- K27 • Keystore wrapping and backup exclusions require Android confirmation, including invalidated keys, credential storage after unlock and vendor device transfers. The QR identity is public but linkable. Contacts must compare the complete fingerprint and re-verify after key loss. Existing remote copies can reach old recipients until expiry.
- K28 • Handshake and actor timing, on-device CameraX analysis, SQLite full-disk failure, rolling foreground-service restarts and notification Stop need physical validation. New sends are paced at five seconds per peer. Direct receipt latency and relay throughput remain unmeasured. Completed records still occupy bounded history capacity until expiry.
- K29 • Debuggable APK, static recipient compromise, metadata exposure, device clock manipulation and unverified routing hints preclude sensitive conversations. T25 source review leaves dependency monitoring, Gradle lock/verification (L7), physical inspection and owner security acceptance open.

## Open after 0.4-6 (2027-01-01)

- Unsaved senders allow unsolicited messages and slot filling by anyone with the recipient's public QR. There was no block list then; D43 added blocking by identity, which a new identity still evades.
- The D35 and D36 baseline had no independent review when first installed. The later Phase 5.1 independent source review found and prompted direct-retry, list-key and receipt corrections; physical security acceptance remains open.
- A held direct message retries at a bounded pace on a stable connection: short backoff for the first eight attempts, then at most hourly, with 32 durable attempts and original expiry. Battery effect is not measured.
- Relayed delivery of the larger plaintext has host coverage only; it needs device C.

## Phase 5.1 alpha residual risks

- Public alpha testing is explicitly limited to consenting friends and non-sensitive content. The artifact uses the existing debug signing key and is debuggable; a maintained non-debug signing workflow is unresolved. No project license has been selected.
- Unverified HELLO IDs can misdirect or stall routing while a hostile local link is present. They are no longer shown as verified contacts. Link authentication and secure capability negotiation require a future reviewed protocol change; mixed older builds may repeatedly reject the new text form until expiry.
- Anyone with a recipient's public QR can create sender keys and fill the bounded eight request slots. Ignore hides old history but does not block future attempts; changing identity can evade per-sender limits. Control and transfer budgets bound honest-node work, but nearby hostile traffic and battery impact require measurement.
- Phone UI and direct delivery evidence must not be generalized to multi-hop, locked-screen, Doze, large-font accessibility or diverse OEM reliability. All earlier acceptance gates remain pending.
- Incoming frame bursts are dropped when the 64-task actor queue is full instead of stopping the mesh. Transport-level load and battery behavior against hostile nearby traffic remain unmeasured. An unauthenticated HELLO can still occupy a claimed routing ID and delay a legitimate connection; no false authenticated receipt is implied.

## 0.6.0-alpha public channel residual risks

- Public posts carry the author's identity key and card name to every phone that receives them and cannot be recalled. New identities get past per-author limits and blocking; only the global item limit and storage caps hold.
- A hostile neighbor can fill a joined discussion channel's 64-post history with new identities at up to 30 items per minute. Announcement channels are not affected.
- Offers reveal channel IDs of stored items to direct neighbors. Repeated offers add a small idle traffic load; battery effect is not measured.
- A phone that has not received a new publisher list keeps accepting posts from a removed publisher.

## 0.6.0-alpha residuals after review and load testing

Not corrected. The independent review and its status are in [the review record](../tests/evidence/phase-06-independent-review.md).

- Relay offers stop after three per connection (D36). A link that keeps losing frames without dropping can strand a message until it reconnects: in simulation at 30% frame loss, 14 of 20 arrived before reconnecting and 19 after.
- One hostile neighbor can fill the 256 waiting relay slots for up to a day. Own messages are unaffected.
- The replay ledger holds 4,096 records for 24 hours, so a phone receives at most about 2,000 messages a day.
- The display history keeps the newest 512 messages in total, so a quiet conversation can leave the Chats list. The contact stays.
- A group ID is not bound to its owner, and a declined invitation can reappear before the owner processes the decline.
- A neighbor can probe whether you joined a channel whose ID it knows. Seen public items are not persisted, so a cleared post can return and notify again after a restart.
- A pending group copy to a member you blocked shows as pending until it expires.
- Rotating the screen during a send can send the message twice.
- Edits made while the mesh is stopped reload and re-verify stored public items; the time is not measured.
- One phone has been tested. Linking, transfer, reception, locked-screen behavior, battery use, rotation and large fonts are unverified.
- The corrections made after the independent review have not been reviewed again.
