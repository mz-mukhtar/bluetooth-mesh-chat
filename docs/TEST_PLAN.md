# Test plan and phase gates

## Phase 4 host checkpoint

The controller regression suite now checks that a late fatal callback from a previous run cannot stop a new session and that repeated Stop ends one run once. Existing timer tests advance uptime and elapsed clocks separately. Router and SQLite tests continue to cover restart, expiry, retry and atomic receipt handling. T26–T33 physical portions remain NOT RUN and are listed in the field guide. A JVM timer advance is no evidence of Bluetooth operation during Doze.

## Phase 5 host checkpoint

SecurityTest checks encrypted local names across Vault restart and the fixed synthetic service policy. SqlJournalTest exercises migration from a version 1 database, protected archive visibility after expiry and restart, and history clearing. ConversationStateTest checks queued, sending, forwarded, delivered and expired labels, duplicate display suppression and durable status after Stop. Existing router receipt-forgery and replay tests continue to gate Delivered. Protected offline storage commands use the same SQLite writer and encryption path; device verification of Keystore and permission-denied UI remains pending. These host results support parts of T34–T38. Compose accessibility, camera, permission prompts and actual BLE service behavior remain physical acceptance tasks.

Status: planned, no Android build or physical measurement in Phase 0. The owner approves each gate. Where test fixtures simulate behavior, label them as simulation; an emulator cannot substitute for physical radio evidence. Test results distinguish pass, fail, blocked, not run and inconclusive.

## Test matrix

| ID | Phase | Test / required evidence | Requirement |
|---|---|---|---|
| T01 | 1 | Offline mode on A/B: airplane mode + Bluetooth enabled only, Wi-Fi/data off; synthetic frame exchanged, inspect manifest no runtime internet permission. | R01 |
| T02 | 1 | Clean clone Gradle wrapper assemble, unit/lint, debug install; dependency/version evidence. | R13 |
| T03 | 1 | Per-device capabilities: OS/API, capability flags, scanner/advertiser, GATT client/server, simultaneous roles on A/B/C; unsupported state reported. | R13 |
| T04 | 1 | Direct A↔B bidirectional synthetic frames with only A/B active; test ASCII, Unicode bytes, small and multi-fragment, exact bytes, no duplication. | R02 |
| T05 | 1 | Denied/revoked permissions and Bluetooth off; clear UX, safe stop/recovery. | R14/R17 |
| T06 | 1 | No unsupported API crashes; disconnect/reconnect, GATT resource cleanup and timeouts. | R14 |
| T07 | 1 | User-enable FGS, lock both phones; existing data transfer and new filtered discovery/reconnect (keep one radio peer out initially then bring near); record notification, timings, model and settings. Record locked reception, existing link and new discovery separately; natural sleep is the primary evidence (D22). | R08 |
| T08 | 1 | User stops mesh and relay; scan/advertise/connection cleanup; no hidden restart. | R17 |
| T09 | 2 | A and C in range, B available; direct A→C preferred and tested with B disabled too; no unnecessary forwarding. | R02 |
| T10 | 2 | Physical A↔B↔C, A↔C unavailable confirmed, synthetic A→C through B; observed path, B-off negative control. | R03 |
| T11 | 2 | Fake network fallback: direct path fails mid-transfer then B path delivers; no duplicate display, true receipt later. | R02/R03/R05 |
| T12 | 2 | Time-separated A-B then B-C encounter; B persists queued frame through disconnect, delivers later within expiry; Wi-Fi/data off. | R01/R03/R04 |
| T13 | 2 | Simulated cyclic/dense graph; duplicate suppressions, hop count and per-peer limits, no endless traffic; exact ID collision with different digest rejected. | R05/R16 |
| T14 | 2 | Malformed frames, lengths, unknown versions, duplicates, inconsistent fragment counts, reassembly timeout, disconnect and max frame; fuzz parser deterministically. | R05/R12 |
| T15 | 2 | No-contact/partition and expiry; persisted queue; forward-at-limit local accept only; expired messages not revived on reboot/clock backstep. | R04/R05 |
| T16 | 2 | Link accepted != endpoint delivered; no false UI delivery with disabled C; status labeled lab receipt until P3. | R04/R09 |
| T17 | 2 | Storage pressure, peer/global rate caps, retry limit/reconnect churn, per-peer ledger bounds, duplicate with shorter valid path; no unbounded buffers. | R05/R12/R16 |
| T18 | 3 | Separate identities and QR pin offline, matching fingerprint, signature/encryption roundtrip with verified contact. | R06/R07 |
| T19 | 3 | Wrong key, self-contact, malformed QR, tampered descriptor, no implicit re-trust after change. | R07 |
| T20 | 3 | Header/ciphertext/signature tamper, unknown sender, unsupported mode/suite, replay; fail closed. | R06/R12 |
| T21 | 3 | Forged/wrong sender/digest/origin receipt rejected; authentic independently routed receipt marks Delivered only once. | R06/R09 |
| T22 | 3 | Restart retains valid keys and pinned contacts; documented key loss and re-verification behavior using disposable test state. | R07 |
| T23 | 3 | Across A/B/C encrypted chat; B can't decrypt, storage/log inspection no plaintext or keys; no plaintext fallback; protected backup/local history. | R06/R11 |
| T24 | 3 | Authentication parser fuzz, bounded key types, signature/context vectors, nonce/library integration negatives. | R06/R12 |
| T25 | 3 | Independent review of threats, dependency versions, licenses, secret handling; no release claim; unresolved issues documented. | R06/R12 |
| T26 | 4 | Locked-relay chain A→B→C while B locked and existing link available. | R08 |
| T27 | 4 | Locked B discovers a new peer (no preexisting link); test C locked too after normal unlock/relock. | R08 |
| T28 | 4 | App switching/screen off, scan filter, Doze/battery saver/OEM policy separate cases; repeated run results. | R08 |
| T29 | 4 | Process interruption and owner-approved resume, persistent outbox/ledger/inbox no duplicates; identity retention. | R04/R08 |
| T30 | 4 | User Task Manager stop/force-stop, revoke permissions, Bluetooth off, reboot-before-first-unlock (if authorized); behavior visible, never circumvent user stop. | R08/R14 |
| T31 | 4 | Restore mesh only with owner/user authorization; validate explicit stop, notification and consent state. | R14/R17 |
| T32 | 4 | Matched baseline vs mesh battery, device thermal and CPU observations; 30min smoke plus 2h target window where practical. | R15 |
| T33 | 4 | Reconnection time and reliability under repeated range loss; no crash, expired queue cleanup and controlled retry. | R08/R15 |
| T34 | 5 | UI status semantics queued, sending, relaying or forwarded (not delivered), delivered, expired/failed; history stable after restart. | R09/R10 |
| T35 | 5 | Usable contact QR, compose, relay/mesh settings, nearby permissions and stop actions; consent visible. | R10/R17 |
| T36 | 5 | Empty states, offline indicator, accessible labels/touch targets, dynamic text, dark/light theme; no proprietary UI copy. | R10 |
| T37 | 5 | Lock notification redaction, no cloud sync, delete local data only confirmed; privacy/settings explanations. | R10/R11 |
| T38 | 5 | No regression in direct, multi-hop, security and background gates; no unapproved features. | R01–R14 |
| T39 | 6 | Pure deterministic simulator supports different graphs, peer churn, delay/loss, direct-only baseline, bounded flooding; reproducible seeds/config. | R13/R15/R16 |
| T40 | 6 | 3/10/25/50/100 simulated nodes (not radio proof), multiple traffic rates and partition scenarios; report memory/queue/transmission overhead. | R15/R16 |
| T41 | 6 | Local diagnostics correlate actual link events, observed hops and failures; distinguish inferred topology; latency measurement clock basis. | R15 |
| T42 | 6 | Export sanitized metrics with owner consent, no payload/raw IDs/MAC/location; capped logs. | R11 |
| T43 | 6 | Regressions and stress with configurable bounds and invalid inputs. | R12/R16 |
| T44 | 7 | Controlled campus locations, physical measured direct and multi-hop availability, negative relay-off control. | R15/R16 |
| T45 | 7 | Stationary and mobile volunteers, true disconnected-time store/carry/forward, different building/obstacle cases. | R03/R15 |
| T46 | 7 | Trial delivery rates, p50/p95 latency, hop distributions, queue/drop metrics, battery overhead with actual N and duration. | R15/R16 |
| T47 | 7 | Consent, privacy-safe evidence, anonymized summary, limitations and next recommendations; no extrapolated guarantee. | R11/R15/R20 |
| T48 | 5.2 | Upgrade the published v2 database: identity, contacts, aliases, history, queue, requests and replay records survive; a failed migration changes nothing. | R21 |
| T49 | 5.2 | Signed identity card round trip with Amharic and Arabic names; tampered, oversized and unsupported codes; old `OM1` codes. | R21/R07 |
| T50 | 5.2 | Duplicate scan, same name with a new key, 256-contact cap, search and removal. | R21 |
| T51 | 5.2 | Block and unblock: no request, receipt or notification from a blocked identity; request limits still hold. | R21/R12 |
| T52 | 5.2 | Name update only through an authenticated message; local alias wins. | R21 |
| T53 | 5.2 | One notification per new stored message; none for duplicate, relay-only, outgoing, blocked, muted or visible conversation. | R22 |
| T54 | 5.2 | Default notification has no name or text; preview only after opt-in; tap opens the conversation. | R22/R11 |
| T55 | 5.2 | Denied permission, unread state after restart and locked-screen behavior on phones. | R22 |
| T56 | 5.2 | Topology report signature, replay, freshness, size, count and rate limits; off by default. | R23 |
| T57 | 5.2 | Observed, reported and stale links stay distinct. | R23 |
| T58 | 5.2 | Message inspector shows only recorded evidence; a hop count never becomes a named path. | R23/R09 |
| T59 | 5.2 | A/B/C direct, negative control, forced relay, reverse and store-carry-forward on phones. | R03/R23 |
| T60 | 5.2 | Group create, invite, accept, decline, add, remove, leave, close. | R24 |
| T61 | 5.2 | Forged, replayed and out-of-order membership updates; unauthorized and removed senders. | R24 |
| T62 | 5.2 | Per-recipient partial delivery, offline member, restart, duplicate handling. | R24/R09 |
| T63 | 5.2 | Group member and queue capacity under fan-out; a relay cannot read content. | R24/R05/R06 |
| T64 | 5.2 | Three phones: group conversation direct and relayed. | R24 |
| T65 | 5.2 | Channel code and post signatures; forged ownership, unauthorized announcement, cross-channel substitution. | R25 |
| T66 | 5.2 | Replay, rate, storage, hop and expiry limits; private traffic is scheduled first. | R25/R16 |
| T67 | 5.2 | Join, leave, mute, block author; channel notifications off by default. | R25 |
| T68 | 5.2 | Three phones: channel post direct and carried by an opted-in relay. | R25 |

Phase 8 requires a dedicated, owner-approved test plan/ADR (hardware compatibility, wire fixtures, role capability, power, privacy, regression). No automatic implementation.

## Initial acceptance and experimental thresholds

Provisional lab targets for reproducibility, not guarantees. Owner may tune only with recorded evidence or ADR:
- Direct baseline: 20 unique synthetic frames each direction, at least 19/20 acknowledged at destination within 15s in stable controlled near-range (repeat with fragmentation; note size and timeout). 0 incorrect/duplicate deliveries. Record all failures.
- Forced relay: 20 unique sends A→C and 20 C→A, >=19/20 within 30s in stable two-link setup after discovery; 0 unexpected direct paths, 0 duplicate delivered messages. If rate/latency fails, keep phase blocked or explicitly owner-approved with documented limitation.
- Delayed path: 10 messages queued, establish later encounter within lifetime; 10/10 eventually committed and endpoint-confirmed in controlled case; record waiting and active transfer delay separately. Negative B-off control must not mark delivered.
- Lock smoke P1: existing link and new peer discovery during 10–15 min locked condition; record evidence for each device/role, at least 5 synthetic transfers per case. A single failed required condition blocks broad background claim. Per D22, only natural-sleep runs decide the result, the three cases are reported separately, and missed or invalid slots are counted apart from communication failures.
- P4: repeat screen-off/locked cases for each device and role at least three times, with 30min smoke and target 2h window where practical. Measure percentile delays, failures and power; report supported/unsupported conditions. If time window shorter, mark test incomplete.
- Security: 100% negative test rejection, no plaintext/key leaks observed at relay, exact duplicate idempotence, no delivery on forged/invalid receipt. This is not a formal audit.
- Campus: descriptive measurements rather than invented targets; after pilot, owner sets realistic service goals. Never round a tiny sample into generalized reliability.

## Metrics and formulas

Use unique immutable test message IDs, anonymous session aliases and bounded logs.
- Delivery rate = unique authenticated endpoint-received messages / unique send attempts (including undelivered by deadline). Report numerator, denominator and timeout window. In P1/2 label synthetic endpoint results, not crypto verification.
- End-to-end latency = sender enqueue to validated recipient receipt at sender using sender monotonic clock (includes ACK return); optionally destination reception latency with independently calibrated clocks and explicit skew/error. Label separately; no cross-device monotonic subtraction.
- Hop count = links traversed on observed successful route; direct 1, A-B-C 2. Log actual path on instrumented test nodes, not assumed from count alone; report missing evidence.
- Link RSSI = samples in dBm by device/location context; not a distance conversion. Physical distances measured separately with consent.
- Control/forwarding overhead = link frames, fragments/bytes, duplicates, retransmissions per unique delivered message. These are application-level proxies, not measured physical airtime unless a suitable separate instrument is used.
- Availability/reconnect = time from eligible encounter to peer READY; distinguish discovery and connect time, and disconnected-duration wait.
- Battery = percent/charge counters or power tooling for matched baseline and mesh runs; report device, brightness, radios, duration, workloads, temperature if available and limitations. Raw percentages are coarse.
- Report p50/p95 only when dataset/sample count known; for small samples include individual values. Record attempts, drops, queue depths and reasons.

## Evidence rules

Use tests/evidence/TEMPLATE.md and FIELD_TEST_GUIDE.md. Commit sanitized summaries, fixture seeds, aggregate CSV only. No raw Bluetooth packet with personal messages, serial numbers, full keys, private logs or actual participant names. Missing evidence stays NOT RUN or BLOCKED. Every claimed gate must list exact test IDs and owner acceptance. Unit tests prove logic, not physical radio behavior.

## Sprint host coverage

Run both JVM suites with the [build instructions](LOCAL_SETUP.md). RouterTest drives canonical frames across deterministic encounters and checks T09–T17 with serialized journal records. MeshLinkTest exercises profile isolation and fragmentation. Retain all Phase 1 tests. See [Phase 2 evidence](../tests/evidence/phase-02-host.md).

SecurityTest covers QR image round-trip, malformed contact data, pin changes, keyset loss, signed context and canonical vectors, recipient-only decryption, signature/header changes and forged/replayed receipts (T18–T24). SqlJournalTest targets API 35 under Robolectric with a software test wrapping key and SQLite transaction failure. T25 includes independent source review and dependency evidence. Device-only obligations are in the [combined procedure](FIELD_TEST_GUIDE.md#combined-03-secure-lab-phone-acceptance).

## Phase 5.1 controlled alpha checks

Host tests additionally cover ASCII, multiline, Amharic, Arabic, emoji, mixed Unicode, the 1024-byte boundary, invalid surrogates, blank and oversized input, exact encrypted round-trip and recipient receipt. SQLite failure injection checks atomic unknown-sender admission; an ignore test checks archived plaintext removal with replay protection retained. Router tests cap inbound inventory responses. On-device UI checks cover installation without data loss, composer with keyboard, navigation, Settings/About, theme, contacts, local link map and notification privacy. A single direct synthetic test on compatible A/B may establish only that observed path; three-device relay, locked/background operation, security acceptance, load and accessibility remain separate pending tests.
## Phase 5.1 release review regression

The independent review of the `0.5.0-alpha` candidate identified three cases to keep in the host suite: a rejected unknown-sender text must retry on the same still-ready link after cooldown and survive journal reopen; distinct message IDs with equal Java hash codes must have distinct Compose item keys; and a sealed receipt remains sendable after Ignore removes the sender descriptor. The first eight direct attempts retain short bounded backoff, later direct retries are at most hourly within the durable 32-attempt/24-hour limits, and relay budgets remain unchanged. An incoming task burst must be bounded without a process-fatal mesh shutdown; physical radio stress remains pending.
