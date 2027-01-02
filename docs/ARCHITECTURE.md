# Architecture baseline

## Phase 4 lifecycle

The foreground service continues to own BLE and the secure actor independently of the activity. A run UUID gates late adapter and storage callbacks. The controller also gates a late fatal callback by generation and makes Stop idempotent. Service Stop cancels the actor and adapter, including queued callbacks and GATT resources. The actor reports recovered and expired queue counts without payloads or identifiers. Its bounded five-second idle check is event-interrupted, uses no wake lock, and may be deferred by device sleep. The previous natural-sleep test remains the primary physical evidence.

## Phase 5 data and screens

The Compose application has Chats, Contacts, Settings and a separate Diagnostics screen. Activity recreation changes navigation state while the foreground service owns BLE, routing and cryptography. `MeshStorage` serializes protected offline library reads and local contact/history edits with the secure actor. The active actor publishes a bounded view of at most 120 decrypted display entries. Names and history remain encrypted in app-private storage; a theme preference stores only the appearance choice. Contact slots remain stable and map to cryptographic routing IDs. The contact name has no identity authority. The archive holds at most 256 encrypted endpoint entries. Its table is created by SQLite migration v1→v2 and existing live history is copied after keyset unlock. Live replay tombstones never hide archived conversations. The router journal stays authoritative for retries, replay and delivery. Stopping the service removes transient Sending labels using the last durable status.

Status: overall design baseline, with the Phase 1 implementation boundary described below. Goals R01–R20 and decisions D01–D26.

## Component model

```text
┌────────────────────────── Android phone ──────────────────────────┐
│ Compose screens / ViewModels                                     │
│   contacts, conversations, message state, settings, diagnostics   │
│           │                                                      │
│ App use cases ──── Local repositories (Room; transaction boundary) │
│   │                             │                                │
│   ├── Identity/Crypto port ── key store + endpoint-only plaintext │
│   │                             │                                │
│   └── Mesh core (pure Kotlin/JVM)                                 │
│       envelope codec → validation → routing/receipt policy        │
│       queue/ledger interfaces, peer scheduler, event interface    │
│                         │                                        │
│                 Transport port                                   │
│                         │                                        │
│ Android BLE adapter (scan/advertise + GATT client/server)          │
│ Mesh foreground service owns radio lifecycle and coroutines       │
└───────────────────────────┬───────────────────────────────────────┘
                            │ BLE only
                       Neighbor phone
```

The app is the only user-facing UI; a relay does not open chat screens to process envelopes. Runtime no socket/internet dependencies. The same application build can send, receive or relay.

## Repo/module targets (Phase 1+)

- `app/`: Compose, lifecycle, app state and Android permissions; Android service orchestrates lifecycle. Room persistence concrete implementation; can extract later.
- `mesh-core/` (Kotlin/JVM): transport interface, typed protocol codec, router, clocks, storage ports, event types; testable without Android framework. Phase 1 starts with interfaces and direct transport tests, Phase 2 adds forwarding.
- `transport-ble/` (Android library or package initially): Bluetooth adapter, scanner, advertiser, server/client, fragmentation/operation queue, connection scheduler. May be a package in app if simpler; document physical module choice before implementation.
- `crypto/` (optional package or module in P3): library-backed secure envelope API; no pure-core crypto implementation. Test fakes never built into real-message release paths.
- `tests/`: field evidence, scenarios, fixtures; code tests beside modules. `scripts/`: local tooling. No network service.

## Core interfaces (conceptual, implement idiomatically)

```text
Transport.start/stop(), events: PeerSeen/PeerReady/PeerLost/FrameReceived/Error
Transport.send(peerHandle, bytes): link result (not endpoint delivery)
EnvelopeCodec.encode/decode bounded canonical frame
PeerDirectory.lookupReady(destinationId), bounded neighbor snapshot
QueueStore.enqueue/claim/markLinkAccepted/expire, persisted atomically
SeenLedger.insertIfAbsent(messageId, digest), perPeerTransferLedger
Router.onEnvelope(), onPeerReady(), onReceipt(), onTick()
CryptoProvider.encryptAndSign()/verifyAndDecrypt(), contact keys (P3)
Clock, RandomSource (test deterministic; production secure randomness for IDs/crypto)
DiagnosticSink(event without payload/key)
```

Do not bind routing identity to Bluetooth MAC or friendly nickname; advertisements can rotate identifiers, and names aren't unique. Neighbor handle is transient link-local state, separately mapped to claimed app peer ID at HELLO. In P3 a pinned contact identity or validated envelope signature has cryptographic meaning; an unauthenticated HELLO must never establish contact trust.

## Flow

1. User opens app, grants Nearby permissions, enables mesh; service starts visible while permitted. Radio advertises a fixed application service UUID and runs filtered scanning. Profile capability checks guide user if unsupported.
2. Neighbor encounter: bounded scheduler establishes one useful GATT connection, discovers service, sets notifications/indications, negotiates frame parameters, exchanges HELLO and limited inventory. Simultaneous connection races resolve after HELLO; don't use permanent MAC identity. Back off on failure.
3. Sender creates random message ID, binds destination and immutable headers; in P3 encrypts and signs using verified contact keys. Persist outbox before attempting transmission.
4. If recipient is a ready neighbor, schedule direct transfer first. If not ready, or transfer/receipt times out within limits, choose eligible relays with forwarding budget. If none, keep in outbox.
5. Receiver of a complete valid envelope persists before acknowledging link acceptance. If destination is self, validate/decrypt once and persist inbox + generate receipt atomically; if another identity and relay enabled, store opaque envelope with hop count and expiry. Duplicates don't create duplicate UI entries.
6. On future contact, relay exchanges inventory and resends only eligible envelopes, respecting cap, remaining lifetime/hops and ledger. A receipt is separately routed to sender, verified against destination and original ID. Delivery is not inferred from relay ACK.
7. On service stop, release GATT, scans, advertising, coroutines; persist state. After user-driven restart, rehydrate unexpired queues and recent seen ledger. Bluetooth disabled, permission revoke, user stop, and reboot do not silently bypass OS restrictions.

## Android details

- BLE peripheral/connectable advertiser + GATT server; central + GATT client. BLE roles do not map to app sender/receiver (either direction can transfer on a link).
- One custom primary service with a write-with-response RX characteristic and indication/notification TX characteristic plus CCCD. Client may send to server by write; server uses indication/notification to client. Prefer indicated/acknowledged transport initially; still require application link commit ACK after durable complete-frame handling.
- Use filtered scanning against service UUID in actual transmitted data; advertise minimal anonymous data (no recipient/message text/long-lived IDs). Disclose if persistent UUID reveals app participation.
- Client/server callbacks serialize operations; safe cancellation and timeouts; use actual negotiated ATT MTU; close every GATT object; check SDK-specific API signatures and permissions.
- Use a user-started appropriate foreground service with visible status, Stop action, and runtime permissions. No hidden service or periodic scan wakeup workaround. Confirm current FGS declaration rules and notification permission UX. No reliance on companion device pairing for all strangers.
- Normal first-unlock required; device-protected storage/direct boot is not initial scope. If process dies, resume only when allowed/user-driven; saved queue survives.
- Database integrity: primary key messageId; store immutable digest to detect conflicting reuse; enqueue atomic; distinct outbox/relay/inbox tables; persisted seen and per-neighbor ledger; indexed expiry; cleanup. Avoid destructive migrations; write tests.

## Diagnostics and scalability

Each log event has local monotonic timestamp for durations, optional wall time for cross-device analysis, randomized test-session node alias, event kind, message-ID hash/fixture correlation, link role, RSSI if measured, hop count, queue depth, reason. No body, private key, full contact key, MAC, raw payload or GPS. Exact traces only opt-in debug lab, not permanently in envelope or global analytics. Correlate multiple devices' logs to infer observed paths; never hallucinate topology or routes beyond evidence.

Start with max 4 simultaneous peers, 256 cached relay envelopes or 1 MiB, bounded batches; tune after load and radio evidence. CPU/battery tradeoffs measured. A powered stationary phone may run the same opted-in app as a relay; no special hardware for MVP. No exact indoor/outdoor range or campus coverage promise.

## Phase 1 implementation boundary

The Android BLE adapter lives in the `app` module's `ble` package. It
implements the `mesh-core` transport port. The JVM module owns lab framing, value sizing, admission and address memory,
fixture verification and link state. A user-started connected-device service owns
the adapter and its in-memory diagnostics. UI and radio callbacks are serialized
on the main looper. The Compose UI offers fixed fixtures and a bounded, explicit
locked-screen test run. Notification visibility is a lab prerequisite on API 33+.

Session lifecycle and the locked test live in `LabController` and `LockTest`,
which have no Android imports and run in app JVM tests. `LabService` supplies the
platform side: foreground state, adapter state broadcasts, clocks, timers and
the optional wake lock (D20, D21). A locked test identifies its target by session
UUID; link handles are valid only for one connection.

## Phase 2 implementation

The pure JVM Router owns the bounded working set and serializes a changed subset through Journal. It publishes memory changes and returns a commit frame only after a successful transaction. Android MeshDatabase uses SQLiteOpenHelper under noBackupFilesDir. A single table with explicit box tags and primary key message ID enforces uniqueness across inbox, relay, outbox and replay records. Expiry uses a bounded in-memory scan. SqlJournal commits changes, deletions and the clock watermark together. Forwarding attempts persist before dispatch. In-flight exchanges are volatile and recover via bounded retry. MeshLinkTest exercises the extra profile on LabLink with the existing chunk and MTU machinery.

## Phase 3 integration

LabService owns one user-selected profile and its generic foreground notification. MeshSession processes at most 64 buffered events with one IO worker and an exclusive database writer. Radio dispatch stays on the main thread. A session ends on user Stop, radio shutdown, permission loss, fatal storage failure or overload. A service-scoped timer checks deadlines and scheduling while active. After restart the user explicitly selects relay participation again. A claimed mesh greeting maps a temporary connection to a routing ID. Pinning occurs only through the local QR panel. A relay can carry traffic without either contact. SecureEndpoint owns endpoint operations. Vault loads encrypted keysets, LocalProtection binds records to database keys. See [security details](SECURITY_DESIGN.md).

## Phase 5.1 application boundary

The Compose chat composer accepts validated Unicode text and calls `MeshSession.sendDraft`; the service checks the pin, clock and capacity, encrypts through `SecureEndpoint`, and reports success only after `Router.enqueue` commits the outbox. Diagnostic fixed fixtures remain separate. `Router` stages an unknown-sender admission; `SqlJournal` persists its counter in the same transaction as inbox and receipt and the endpoint updates memory after commit. Ignore removes archived plaintext while keeping replay markers. The live map shows only local usable links and anonymous scan observations. Its node coordinates are illustrative, not physical positions; mesh HELLO identities and relay claims are not cryptographically verified. The About and Settings screens read local state and use browser intents/native sharing without an Internet permission.

## 0.6.0-alpha modules

`Workspace` holds every durable operation and is shared by the running `MeshSession` actor and by edits made while the mesh is stopped (`MeshStorage`). It coordinates `Router` and `SqlJournal` (private envelopes), `ContactBook`, `Inbox` with `Notifier`, `Traces` (route records), `GroupBook` and `Bulletin` (public channels). Database version 3 adds an encrypted, key-bound `records` table for these; no new store engine. Topology reports live only in memory (`TopologySharing`, `mesh-core/Topology`). `ContactScreens`, `GroupScreens`, `ChannelScreens` and `MeshScreen` render `MeshView` snapshots.

Scheduling order on a link: private exchanges first, then at most one public offer every 5 seconds while none is waiting. The four-neighbor connection limit is unchanged.
