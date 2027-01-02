# Decision register

## Phase 4 software checkpoint

On 2027-01-01 the owner authorized combined Phase 4 and 5 development with all earlier physical gates deferred. D31 keeps the user-started connected-device foreground service and the existing low-power filtered scan. The service and controller reject callbacks belonging to an ended session. The secure actor checks timers every five seconds while idle, and link events wake it immediately. No wake lock or automatic restart was added. Physical energy and screen-off behavior remain unmeasured.

## Phase 5 software checkpoint

D32 retains four existing verified pin slots and adds encrypted local names. The on-disk journal advances from SQLite version 1 to 2 by creating a bounded encrypted history archive. Existing inbox and outbox entries are copied into it after the stored keyset opens. The migration preserves message IDs, pins, keys, queues and receipt state. Clearing history removes archive rows and local plaintext history fields without deleting the routing journal or identity. An expired local message remains in the archive until the oldest-first 256-entry cap removes it.

D33 keeps a hard-coded fixed synthetic message policy at the secure session boundary in the current development build. The conversation composer accepts drafts, but only `fixture-0001` can be submitted over BLE. Enabling personal text requires a later owner-approved code change after security acceptance. Diagnostic insecure fixtures remain in a separate profile.

D34 keeps contact, identity-name and history controls available while radio service is stopped. Offline edits take the same single-writer mutex and Keystore-protected SQLite path as the running service. A successful QR pin is reflected in the durable view before the UI clears its candidate; unexpected transaction failures stop the secure actor. Archived history remains visible after live rows become replay tombstones. Stop removes transient Sending labels using the last durable status.

Baseline 2026-12-31. "Established" reflects owner direction; "proposed baseline" is a reasoned default to use for planning, pending owner confirmation and actual device evidence; "deferred" requires a later decision. Significant changes require an ADR and owner approval.

| ID | Status | Decision and rationale |
|---|---|---|
| D01 | Established | Offline phone-first network; direct A↔C when reachable and relay A→B→C otherwise; general-purpose, campus first. |
| D02 | Established | End-to-end private messages; intermediate nodes cannot read content. |
| D03 | Established | Three Android phones initially; lock/background requirement; willing participating devices as relays; stationary phone possible. |
| D04 | Established | No public campus channels initially; ESP32 later. Original UI with familiar messenger interaction patterns. |
| D05 | Proposed baseline | Native Kotlin, Compose, coroutines/Flow, Room. Start with clean JVM mesh-core module, Android BLE adapter and Android app; avoid excessive module fragmentation. |
| D06 | Proposed baseline | Application-level mesh on connectable BLE discovery and GATT bidirectional transfers; not SIG Mesh. Legacy advertising fallback and negotiated chunk sizing. |
| D07 | Proposed baseline | Visible user-started foreground service, filtered scan, role concurrency bounded; start testing locked/background in P1 (not P4 alone). Validate service type and target policy locally. |
| D08 | Proposed baseline | Min SDK 31 (Android 12) for first prototype IF all three phones support it. If not, owner decides backward compatibility vs device substitution before scaffolding. Pin current compatible SDK/toolchain after actual workstation audit. |
| D09 | Proposed baseline | Direct first; controlled, bounded store/carry/forward with exact message IDs, per-peer ledger and limited inventory exchange. No dynamic routing algorithm as initial implementation. |
| D10 | Proposed baseline | Wire framing v0 draft; compact fixed binary core and chunk framing, protocol versioning; use canonical deterministic bytes for cryptographic context. Config values are experiment defaults, not performance claims. |
| D11 | Proposed baseline | Authenticated contact keys (QR), library-backed per-envelope HPKE plus digital signatures (Tink Java candidate) for asynchronous messaging; Phase 3 dependency/security review before acceptance. No forward secrecy claims for static recipient keys. |
| D12 | Proposed baseline | Local-only diagnostics, no content/key logging; opt-in pseudonymous lab hop traces separated from signed messages, local CSV/JSON exports. |
| D13 | Proposed baseline | No runtime internet permission or cloud service. Dependency downloads permitted while building. No external publication by agents. |
| D14 | Deferred | Public channels, groups, cross-device sync, iOS, internet relay, Wi-Fi Aware, ESP32, richer crypto ratcheting, production distribution require later scoped approval. |
| D15 | Proposed baseline | Provisional settings: 1 KiB UTF-8 text, 4 KiB signed/encoded envelope, 6 links max, 24h lifetime, 4 concurrent neighbors, 3 retry attempts per encounter, 256* envelopes/1 MiB relay store, rate limits. See protocol for exact policy and tuning method. *whichever limit first. |
| D16 | Proposed baseline | User-selected mesh enable, relay toggle and user stop; no concealed autostart; private notifications off by default. |

See RESEARCH.md for sources and RISKS_AND_OPEN_QUESTIONS.md for pending decisions. Avoid freezing dependency versions, BLE performance or crypto implementation until the relevant phase verifies them.

## Phase 1 implementation decisions

| ID | Status | Decision and rationale |
|---|---|---|
| D17 | Implemented, phone evidence pending | API 31 minimum based on owner confirmation that A/B/C support Android 12 or later. Internal app ID is `org.offlinemesh.chat`. Compile and target API 35 with the pinned toolchain in [local setup](LOCAL_SETUP.md). |
| D18 | Implemented, phone evidence pending | Use a BLE package within `app` and a separate `mesh-core` JVM module. Keep the proposed GATT UUIDs, use indicated TX and require a visible lab notification. Use the [Phase 1 wire profile](MESH_PROTOCOL.md#phase-1-lab-wire-profile-version-1) for exact synthetic frames and link acceptance. |
| D19 | Implemented, phone evidence pending | The user can arm a five-slot lock test for a specific current link or the first ready link. Each slot sends one fixed fixture while the screen is off and the device is locked. Record skipped and late slots. Timers use the running service and are subject to ordinary device sleep. |
| D20 | Implemented, phone evidence pending | Amends D19. The user arms a locked test as either natural sleep (no wake lock) or wake-lock assisted (partial wake lock, released when the run ends, limited to 11 min 50 s). Events name the mode and the CPU sleep time. Slots follow the peer's session UUID across link changes. Normal lab operation holds no wake lock, so an assisted run is not evidence of sleeping-phone behavior. |
| D21 | Implemented, phone evidence pending | The visible lab screen starts the service with `startService`, and the service then calls `startForeground`, so a refused or blocked start can stop without crashing. The service listens for adapter state changes and ends the session when Bluetooth leaves the on state. |
| D22 | Established (owner, 2026-12-31) | Natural-sleep runs, with no wake lock, are the primary T07 acceptance evidence. Wake-lock assisted runs are supplementary diagnostics only. Locked-screen reception, existing-link transfer and new-peer discovery are tested and recorded separately. A missed or invalid scheduled slot is not a Bluetooth communication failure. Procedure and classification are in the [field guide](FIELD_TEST_GUIDE.md#t07-locked-screen-cases). |
| D23 | Implemented, screen-on retest passed | Wire version 1. HELLO carries each end's largest characteristic value and a link uses the smaller one, capped at a provisional 180 bytes. Reason: the client reported MTU 517 while the server reported 512 and 512-byte writes failed. See [Android 14's MTU behavior](https://developer.android.com/about/versions/14/behavior-changes-all#mtu-set-to-517). Revisit the cap with measurements. |
| D24 | Implemented, screen-on retest passed | A peripheral link exists only after the remote enables TX indications. Server connection reports alone take no link slot and are not cancelled. |
| D25 | Implemented, screen-on retest passed | Remember which session was met at an address (in memory, 32 entries, 10 min) and do not dial it while that session has a ready link. |
| D26 | Implemented, screen-on retest passed | Treat a GATT service change on a client connection as loss of every link to that device. No heartbeat or wake lock is added. |

## Sprint decisions • 2027-01-01

- D27 implements D09/D10 using one-ID inventory pages, direct push, distinct mesh and fixture modes, and an immutable binary envelope. Keep the tested GATT adapter and chunk protocol.
- D28 uses platform SQLite transactions with a tagged, single-key journal. The shared key prevents duplicate IDs across boxes and the bounded working set permits atomic inbox and receipt updates without an ORM or schema compiler.

- D29 implements D11 with pinned Tink Android HPKE X25519/HKDF-SHA256/AES-256-GCM and independent Ed25519, no output prefixes. Canonical descriptor and receipt rules are in [security design](SECURITY_DESIGN.md).
- D30 uses Keystore-wrapped Tink keysets, per-record AEAD and an app-private SQLite database. A user-started secure session selects relay on/off until Stop. Only direct fixture lab mode enables legacy lock tests. A new connection starts an encounter while destination cooldowns and total attempts survive reconnect.

## One-sided messaging, retries and visual design (owner request, 2027-01-01)

D35 amends D29. A text is accepted from a sender the recipient has not saved, so only one party needs the other's QR code. Each text carries the sender's 69-byte public descriptor inside the encrypted body. At most 8 unsaved senders are kept, 10 messages each, and further ones are held until the sender is saved or ignored. Unsaved senders are shown as unproven, and saving one asks for a fingerprint comparison. The owner asked for the 10-message allowance. The hold at the limit, the cap of 8 and the fingerprint prompt are implementer defaults the owner may change.

D36 amends the retry budget. After 8 attempts a relay gets no more offers. A recipient that rejected an unknown sender can later save that sender, so direct retry continues on a still-connected link after cooldown. The first eight direct attempts retain bounded exponential backoff (at most one per 5 minutes); subsequent attempts are at most hourly, with a durable limit of 32 attempts and the original 24-hour envelope expiry. The former three-per-connection direct cap could strand a queued message on a stable link. Relays retain the three-per-encounter and eight-total caps. The existing journal's unsigned-byte attempt fields represent the revised counts without a format migration; older records remain readable. An already sealed receipt may continue toward its original recipient after the local user ignores that sender, so a durably accepted message can still receive its endpoint acknowledgement.

D37 sets one app-wide dark and light color scheme, drawn tab icons, a Mesh tab with a live link map, and a pending reason under each outgoing message that states only what the sending device knows.

## Phase 5.1 controlled alpha (owner authorization, 2027-01-01)

D38 permits arbitrary, non-sensitive test text in the secure chat workflow. The service validates nonblank, well-formed Unicode at 1–1024 UTF-8 bytes without trimming. Encrypted durable enqueue must finish before the composer clears. The insecure lab remains a separate profile and the synthetic fixture control stays in Diagnostics. This amends the prior development-only fixture gate; security and physical owner acceptance remain pending.

D39 resolves the independent D35 review's atomicity finding. An unknown sender's protected request counter, inbox entry and recipient receipt commit in one SQLite transaction. In-memory count publishes only after commit. Ignoring an unsaved sender removes their archived plaintext but preserves replay records; it does not block future messages. Inbound inventory responses now have a separate bounded token budget. The unauthenticated mesh HELLO remains a routing hint only: the UI shows an unverified nearby link, never a saved contact identity from that claim.

D40 introduces a centralized navy/cyan Compose theme, adaptive and monochrome M mark, generic notification symbol, structured Settings and an offline About screen. The user may choose a relay preference for the next explicit service start; an active service is not silently restarted. The user authorized a signed debug alpha for controlled testing on consenting devices and publication through a prerelease. No project license has been selected, so source visibility must not be described as an open-source grant. Physical and security acceptance gates remain pending.

## 0.6.0-alpha sprint (owner authorization, 2027-01-02)

D41 amends D04 and D14. The owner authorized notifications, dynamic contacts with signed display names, network observability, private groups and local public/announcement channels, as six separate checkpoints on branch `sprint-0.6`. Group size starts at 8 and saved contacts at 256, both written so they can be raised after measurement. Public content is signed, readable by participating devices and labelled as public. No internet, location or push-service dependency is added.

D42 accepts a link compatibility break with `0.5.0-alpha` for this early alpha. Identities, contacts, history and queued envelopes are preserved by a tested database migration, and all test devices receive the same build. All Phase 1–5 physical acceptance gates remain pending; this sprint does not accept them. Publication needs separate owner approval. Device installation needs the owner's permission.

D43 (Milestone A) replaces the four numbered contact slots with encrypted identity-keyed records in database version 3, capped at 256 saved contacts. A signed version 2 identity card carries the display name; the routing identity still derives only from the public keys. Names travel afterwards only inside encrypted texts to saved contacts. Blocking is stored by identity and refuses every transfer from it. Slot pins and aliases migrate in one transaction; history was already keyed by identity. Delivered and link-accepted rows no longer count against the 256-entry queue limit, and the display archive grows from 256 to 512.

D44 (Milestone B) amends D16. Message notifications are local and on by default where Android permits them, one channel each for private, request, group and public. Without the preview setting they carry no name or text; with it the lock-screen public version stays generic. Unread entries commit in the same transaction as the stored message, so duplicates, relayed envelopes, outgoing messages and restarts do not alert. The visible conversation and muted contacts stay silent. Nothing arrives while the mesh is stopped or the process is dead.

D45 (Milestone C) adds local route records and opt-in topology reports, and changes the secure greeting's mode byte from 2 to 3 (D42): 0.5.0 and 0.6 phones refuse the link instead of failing on the new frame type. Envelope bytes, and so stored messages, are unchanged. Route records are diagnostic only and say "unknown" where this phone has no evidence. Reports use a temporary per-session signing key, carry only link counts and the temporary aliases of neighbors that also share, travel at most two links, and are off by default.

D46 (Milestone D) adds private groups as owner-signed membership with one encrypted envelope per recipient inside the existing envelope format; design and rules are in [the group design](GROUP_DESIGN.md). There is no group key. Initial limits are 8 members, 32 groups and 500 stored group messages.

D47 (Milestone E) adds local public channels as signed, visibly public items with their own frame types and signature context, outside the private routing journal. Channels are joined only by code, carrying other people's channels is off by default, and a link is offered public items only while it has no private exchange in flight. Unrequested offers repeat after 60 seconds so a late join works without revealing subscriptions. Design and limits are in [public channels](PUBLIC_CHANNELS.md).

D48 (Milestone F, integrated audit) queues outgoing texts and receipts under separate 256-entry limits. Before this, a full outbox left no room for a receipt, so the phone refused every incoming message until queued texts expired. A message to a removed or blocked identity now says it is not being sent; its stored envelope and expiry are unchanged, so saving or unblocking the identity resumes it.

D49 (owner direction, 2027-01-02) makes Relay off mean that a phone forwards no third-party traffic: no private envelopes, no public items written by others and no network reports from others. It still sends its own content and receives what is available to it. Public posts therefore travel only directly from their author unless subscribers along the path have relaying on. The setting takes effect when the mesh is next started.

D50 corrects the queue limits of D43 and D48. The 256-entry limit applied to every incoming and relayed record until it expired, so a phone stopped receiving after 256 messages in a day and a relay stopped after about 128 messages with their receipts. Now only unfinished outgoing and relayed envelopes count against 256. Incoming records are bounded by the 4,096-record replay ledger, and relayed records by half of it. About 2,000 received messages in 24 hours remains the ledger's ceiling.

D51 applies the independent review of 0.6.0-alpha to routing, channels and groups: the rules in [the protocol](MESH_PROTOCOL.md), a check on request limits for every text from an unsaved sender, limits that count only valid public items, a publisher list that stays on offer, strangers' posts evicted first and group answers void after a member is added again.

D52 corrects two defects found by load simulation. Resending accepted texts after 30 seconds crowded receipts off a busy link; receipts now go first and an accepted text waits ten minutes. A receipt or carried envelope that left by relay counted against the 256 queue until expiry, so a phone reached through a relay stopped receiving after 256 messages. Once any phone accepts it, it no longer holds a queue slot, within the ledger limits of D50.
