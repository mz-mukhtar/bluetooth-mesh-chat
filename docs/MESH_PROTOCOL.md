# Mesh protocol — v0 design contract

Status: implemented Phase 1 lab profile, wire version 1, with device verification of the corrections pending. The implemented mesh profile below supersedes the proposals where they differ. Maintain a versioned spec and fixtures when changing format.

## Goals and responsibilities

- BLE advertisements advertise discovery, never full messages.
- Bidirectional connected GATT carries logical frames. Either phone can send/receive on any established link.
- Core decides direct-first delivery, queueing and relaying independent of transport.
- Security envelope is immutable after creation; per-hop metadata separate. No keys or plaintext at relays.
- Store/carry/forward with finite resources, no central server, no promise of reachable destination.
- Protocol mode is explicitly LAB_V0 for synthetic fixture transfer P1–P2, SECURE_V1 from P3. Incompatible modes never silently downgrade. Secure builds reject insecure application messages.

## Service and framing proposal

Reserve v0 custom 128-bit UUIDs for internal prototype (random project-specific values, not registered SIG assignments):
- Service: 95143e76-185e-4f61-8788-29cabbdf329a
- RX (write with response): 95143e77-185e-4f61-8788-29cabbdf329a
- TX (indicate; notify fallback only with explicit application ACK): 95143e78-185e-4f61-8788-29cabbdf329a
- Standard CCCD descriptor for TX.

Phase 1 must verify advertisement filter actually matches, characteristic properties/security, and real devices' ability to discover and transfer. No permanent device identity in advertising. Link-local handles ephemeral. Avoid simultaneous duplicate connections with randomized connect backoff and a deterministic post-HELLO rule: for two ready links to same app peer, keep connection initiated by lexicographically smaller peer ID if both exist, otherwise keep current one. Reject self-links; close duplicate safely. Peer ID claims only routing hints, not trust.

Suggested frame chunk header (draft, binary big-endian, bounded):
- version u8, flags u8 (reserved bits zero), transferId u32 (unique per active link/direction), fragmentIndex u16 (zero-based), fragmentCount u16. Total 10 bytes.
- Capacity = observed characteristic-value limit minus 10-byte header, using negotiated MTU and operation overhead. For common writes/indications this is at most ATT_MTU minus 3; verify on both roles; default MTU 23 yields at most 10 payload bytes with this header. Never request a particular MTU and assume it succeeded.
- Use sequential fragments for first implementation, allowing exact duplicate retransmission; receiver rejects conflicting duplicates, invalid index/count, changed metadata or total beyond cap. Bound number of concurrent reassemblies per peer and time out partial state. Reset on disconnect. Reject if capacity unusable. If MTU changes mid-frame, restart transfer with new link-local ID.
- Logical frame = version u8, frameType u8, length u16 + exact payload. Fixed byte order; unknown version/type or trailing bytes rejected; arithmetic checked. A P1 frame of <=4096 bytes total may take hundreds of small fragments; measure and adjust defaults via ADR, never allocate from untrusted lengths.
- Suggested frame types: HELLO(1), INVENTORY(2), REQUEST(3), ENVELOPE(4), LINK_ACCEPTED(5), ERROR(6), LAB_PAYLOAD(7). Secure receipt is an encrypted ENVELOPE kind, not LINK_ACCEPTED. P1 uses HELLO, LAB_PAYLOAD, LINK_ACCEPTED and ERROR. P2 adds inventory/requests and envelopes in lab mode. Add file of normative field sizes and byte fixtures once codec implementation starts.
- HELLO carries protocol/mode, transient peer ID hint (P1), max frame and role capabilities, no key trust assertions. P3 peer routing ID derived from verified public identity descriptor; map volatile link to claimed peer ID, not MAC.
- Inventory lists exact message IDs in capped pages, not content; omit anything not eligible by expiry/hops or already transferred. Request only missing eligible ones. Inventory is untrusted and opportunistic; failure reverts to bounded direct push. Only send to opted-in peers.

## Logical envelope

P2/3 draft, not final serialization. Canonical bytes must be specified before interoperable secure use. Fixed sizes constrain inputs; byte lengths validated before allocation. For P3 use deterministic canonical immutable header encoding (fixed-order binary with domain separator) and explicit ciphertext/signature lengths. Do not sign platform-dependent JSON. Signature/context bind all immutable fields; relays only update outer hop count/age.

| Immutable origin fields | Meaning |
|---|---|
| Protocol version, kind, crypto suite | Known schema; kind text or endpoint receipt; separate lab mode. |
| messageId (16 random bytes) | CSPRNG for unique messages; unchanged on retry. |
| originId, destinationId (32 bytes each proposed) | Hash of canonical identity descriptor; clear routing hints expose metadata. |
| createdAt UTC epoch ms, lifetimeMs | Lifetime bounded; clock skew handled; local age cap. |
| maxLinks (u8) | Immutable origin budget; cap at configured max. |
| payload/ciphertext, signature | P3 opaque ciphertext for destination; signature over immutable header and exact ciphertext. No user plaintext in P2. |
| lengths | Explicit canonical length fields; reject overflow, unsupported formats and malformed encoding. |

Hop header (separate, untrusted): linksTraversed (initial 0, increment on each actual outgoing link; direct delivered at 1, A-B-C at 2), estimatedAgeMs (monotonic residence added at each honest relay). Recipient may accept at count == maxLinks but never forwards beyond. Each forwarding node caps received budget, rejects invalid/decreasing-on-same-path metadata where detectable, and applies its own strict resource/expiry limits. A malicious relay can lie about mutable hop/age; local bounds prevent unbounded resource use but global adversary-proof hop integrity is not claimed. No path identities in default packet; debug paths assembled from opt-in local events.

### Lifetime

Clamp incoming lifetime to configured maximum; reject nonsensical/future timestamps beyond allowed skew (proposed 5 min). Compute effective age conservatively from nonnegative wall-clock delta (within tolerance), propagated age and local monotonic residence, never extend local retained deadline on duplicate or reboot. Persist original arrival wall time/deadline; if clock moves backward or can't be trusted, expire conservatively and log reason. Sender retry must keep same immutable envelope ID and lifetime. Receipt is its own bounded envelope with its own ID and expiry. On endpoint receipt validity, preserve deduplication for the original message and stop local origin retry; other relays age out their copies because delivery termination is not globally guaranteed. Do not use UTC deltas for single-device latency; use monotonic clock.

## Forwarding algorithm (pseudocode)

```text
on origin(message):
  create immutable envelope, hop=0
  persist outbox + immutable digest and seen record atomically
  schedule eligible delivery

on complete_frame(fromPeer, envelope):
  parse and apply size/version/kind/budget/deadline/resource checks
  if id is known with a different immutable digest: reject conflict
  if already persisted/processed: acknowledge only appropriate existing commit; no second UI item
      optionally update stored best lower hop count if valid, never extend expiry
      do not reset same-peer ledger or retry budget
  else if self is destination:
      verify sender/decrypt (P3), reject unknown or unverified sender per contact policy
      persist inbox/seen + enqueue authenticated receipt in transaction
      return link commit ACK (not end-to-end receipt)
  else if relay is disabled or hop budget exhausted: reject relay storage
  else:
      persist opaque envelope + seen/queue/ledger under caps
      link commit ACK after transaction
      schedule forwarding to eligible neighbors

schedule(envelope):
  if expired: mark expired, cleanup; return
  if receipt confirmed local outbox: stop origin retries; return
  if direct destination READY and eligible: prioritize that link
  else select limited eligible relay neighbors (not previous link unless recovery justified)
  skip peers with successful durable link acceptance for this id
  use per-message/per-peer retry counts + encounter-based backoff
  send with incremented hop; wait for link commit ACK (bounded timeout)
  on timeout/failure: record reason; retry only within caps
  on no candidate: keep for future neighbor encounter until expiry
```

Direct priority never artificially prevents indirect delivery. A GATT write completion means frame transport operation success, not destination receipt. Do not mark a message delivered on LINK_ACCEPTED, on presence, or after sending to a relay. A peer can drop stored copies; delivery is confirmed only by endpoint receipt. Received receipts verify sender is original destination, match original message ID + digest/origin/destination, and are encrypted/signed P3. No ACK-of-ACK loops (receipt envelopes get link ACK, never endpoint receipt).

## Limits and experiment defaults

Config in one place; owner and tests record any changed values. Provisional caps, not measured platform capacities:
- UTF-8 text <=1024 bytes, encoded envelope <=4096 bytes, entire logical frame <=4096 bytes (envelope + framing total must fit; cap encoded envelope further by 4-byte frame header); fragment count max 512, reassembly cap 4096 bytes and 2 active assemblies per peer, 60s partial timeout. Validate capacity/count against limits before transfer; no silent truncation.
- maxLinks=6 (direct=1; five intermediate relays maximum), lifetime=24h, min valid lifetime <= max; use shorter test lifetime via test configuration; future tolerance 5 minutes.
- active ready neighbors <=4, connection attempts <=1 per local scheduler initially; per encounter inventory batch <=32 IDs; new peer backoff 2–30s with jitter; operation/transfer timeout configurable (30s initial, measure conservative low-MTU cases); direct attempt timeout before relays.
- 3 attempts per envelope per peer per encounter, 8 total attempts per envelope/peer within its lifetime, cap distinct eligible peers per envelope to 16 per node initially. No reset by rapid reconnect; cooldown 30s growing to 5min. Prefer proven success before adding concurrency.
- Relay store: min(256 envelopes, 1 MiB), outbox 256 or 1 MiB (notify sender if full), seen ledger 4096 live/tombstone IDs; bound per-peer ledger entries by these caps and max distinct peers. Keep seen records through effective expiry plus 5min replay grace; reject new IDs when capacity would otherwise evict live replay records. Evict expired first; avoid evicting sender/outbox unexpired data silently. If relay store pressure forces rejection, send reason and never false ACK.
- Token bucket per peer: start 12 new envelopes/min burst 6; global 60/min burst 20; bound bytes and link admission by separate caps; hostile peers can rotate IDs, so global caps matter. No reliance on auth for DoS prevention.

The numerical defaults are starting hypotheses. Add config tests and simulator experiments for saturated graphs, not hard-coded magic constants throughout code.

## Required protocol tests

Round trip, minimum/maximum, truncated/oversized/unknown frames, invalid fragments, reassembly timeout/disconnect, duplicate ID and collision, cyclic graph, no-link and delayed path, hop cutoff, expiration/clock adjustment, receipt verification, exactly-once inbox effect, queue limits, retry budgets, direct preference and failure fallback. Use deterministic fixtures and clocks. Record schema and hex fixtures without real data as implementation advances.

## Phase 1 lab wire profile (version 1)

Keep the three proposed GATT UUIDs. Use connectable legacy advertising with just the
service UUID, write-with-response RX, and indicated TX enabled by CCCD. GATT status
and LAB link acceptance are separate. All multibyte values are big-endian.

Version 1 replaces the version 0 draft used by build `0.1-lab`, which had no
capacity field in HELLO and failed on real devices. The versions do not
interoperate: a version 1 build rejects version 0 chunks. Install the same build
on every test device.

- Chunk version is 1 and flags are zero. Transfer IDs are positive 31-bit integers
  encoded in the u32 field, starting at 1 per connection and direction. Counts are
  1–512. One ordered assembly per direction. Exact repeats of fragments in the
  current or most recently completed transfer are ignored. Conflicts, gaps,
  overflow, and a 30-second assembly deadline terminate the link.
- The logical frame header is version 1, type u8, payload length u16. HELLO (1)
  contains mode u8 (0 for LAB), a 16-byte random session UUID, maximum total frame
  size u16 (4096), capabilities u8 (bits 0 and 1 for central and peripheral), and
  maximum characteristic value u16 (20–512). Both HELLOs must complete before
  application sends. Session UUIDs change on each service start. Among two ready
  links the smaller UUID in unsigned byte order is the preferred initiator. UUIDs
  are unverified.
- **Value size.** Each end's own limit is its reported ATT MTU minus 3, at least 20
  and at most 180. HELLO is always chunked into 20-byte values and carries the
  sender's limit. Every later transfer uses the smaller of the two ends' limits.
  The 180 cap is provisional (D23), not a measured optimum. A transfer keeps the
  size it was split with; a larger limit applies from the next one. A report that
  falls below the advertised limit or below the transfer in progress closes the
  link. Receivers still accept values up to 512 and validate every frame in full.
- LAB_PAYLOAD (7) contains positive fixture number u32 (31-bit range), fixture
  kind u8 (1 ASCII, 2 Unicode, 3 multi-fragment), and exact expected fixture
  bytes. Fixtures are UTF-8 `BLE`, UTF-8 `Δ✓`, and the byte pattern 0 through
  255 repeated four times. LINK_ACCEPTED (5) contains the fixture number u32.
  ERROR (6) contains a nonzero reserved reason code u8. Phase 1 disconnects
  locally on protocol errors and recognizes incoming ERROR frames.
- Acceptance follows exact fixture validation and in-memory duplicate suppression.
  Acceptance is scoped to this connection and carries no endpoint trust. Maximum
  one outgoing fixture awaiting acceptance per link. No automatic fixture retries.
  Each link retains at most eight queued acknowledgments and accepts at most
  24 fixtures per 10-second window. The session retains the most recent 256
  fixture numbers by peer UUID and checks conflicts within that window.
- **Incoming links.** A server connection report alone creates nothing, because
  Android also reports the device's own outgoing connections there. A peripheral
  link is admitted when the remote writes the TX CCCD to enable indications. Up
  to 16 unsubscribed connections are remembered, with their MTU, holding no link.
- **Duplicates and redialling.** The address a HELLO arrived on or was dialled at
  is mapped to that session UUID for ten minutes, at most 32 entries, in memory
  only. It is not dialled while a ready link to that session exists.
- **Service change.** A central that receives a GATT service change drops every
  link to that device. Android sends no disconnect when only the peer's lab stops.
- The adapter caps live GATT links at four including setup, central setup at
  one, asynchronous callback work at 64, and backoff entries at 32. A fresh
  filtered discovery triggers each connection attempt, with at least a second
  between outbound attempts and exponential per-device cooldowns. GATT setup
  stages time out after 12 seconds, a chunk operation after 5 seconds, and an
  unaccepted outgoing fixture after 30 seconds.
- Reference fixture #1 (ASCII) is `01 07 00 08 00 00 00 01 01 42 4c 45`.
  Acceptance #1 is `01 05 00 04 00 00 00 01`.

## Implemented mesh profile v1 (D27)

Retain chunk v1 and the Phase 1 HELLO layout. Mode 0 selects original fixtures, 1 selects JVM mesh fixtures and 2 selects secure v1. A mismatch closes the link. Modes 1 and 2 use logical type 8 exclusively after HELLO. The payload begins with version 01 and one type byte. All integers are big-endian. IDs are opaque byte strings. Fixed lengths, exact consumption and version checks apply.

| Type | Remaining fields in order |
|---|---|
| 1 | Claimed node 32, relay opt-in u8 (0 or 1) |
| 2 | Inventory of one eligible ID 16, digest 32, proposed link count u8 |
| 3 | Request ID 16 |
| 4 | Links traversed u8, estimated age u64 ms, immutable envelope |
| 5 | Durable link commit ID 16, digest 32 |
| 6 | Rejected ID 16, generic to avoid disclosing private contact status |

Example request including logical header for an all-zero test ID is `01 08 00 12 01 03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00`. One outstanding exchange per neighbor, one active path per envelope. Direct transfers skip inventory. A relay requests missing or improved copies and can confirm an existing durable copy. Unanswered exchanges consume attempts. A 30 s response deadline is followed by a cooldown starting at 30 s and doubling, with the total interval capped at 300 s. New exchanges are paced five seconds apart per connected peer. A missing mesh greeting closes the link after 12 s. Reserve peer slot 16 for direct. A claimed direct commit pauses origin fallback for 30 s pending receipt. Relay copies stop on direct commit. Neither commits nor inventory authenticate peers.

Immutable header (100 bytes) = version 01, suite/profile u8, kind u8 (0 text, 1 receipt), random ID 16, origin 32, destination 32, created epoch ms u64, lifetime ms u64, max links u8. Append body length u16, body 1–2048 bytes, signature length u16, signature (0 lab, 64 secure). SHA-256 over this complete sequence gives the immutable digest. Receipt payload is original ID 16 followed by digest 32. Only a reversed origin/destination pair matching a pending local text can confirm it. No receipt for receipts. Lab endpoint implementation exists only in host tests.

At most 256 outgoing texts wait for receipts, and at most 256 receipts and 256 relayed envelopes wait for a first acceptance, each envelope at most 2216 bytes. All boxes and tombstones together have 4096 slots; finished records stay in them until expiry, and relayed records use at most 2048 (D50). Entries include forwarding metadata separately. Effective deadline is the earlier of creation plus lifetime and local arrival plus remaining propagated lifetime. Age advances using elapsed time and wall time, with a persisted high-water mark on changes and every 30 s while active. A backward step over 1 s below that mark expires live entries and pauses new work until correction. Keep digests through original expiry plus five minutes. Wall time manipulation during downtime can escape detection. Better paths from another neighbor can reduce link count and deadline, retaining attempts.

## Change in 0.4-6 (D35, D36)

Envelope, header and frame encodings are unchanged. Only the encrypted plaintext of a text changed: `0x80` (kind TEXT with the introduction bit), 69-byte sender descriptor, UTF-8 text. Builds up to `0.4-5` reject this, so both ends need `0.4-6` or later; `0.4-6` still accepts the old form from saved contacts. A destination that rejects a transfer is retried as in D36, including on a stable link after cooldown. The durable direct cap is 32 and attempts after the eighth are paced no faster than hourly, within the original envelope expiry. Relay retry policy is unchanged. Already encrypted and stored endpoint receipts remain eligible to send after Ignore removes an unsaved sender descriptor. These changes require no frame or journal migration.

## Phase 5.1 controlled alpha

No frame or envelope encoding changes. The secure composer now accepts arbitrary valid, nonblank Unicode text of at most 1024 UTF-8 bytes. It preserves spaces and line breaks; malformed and oversized text is rejected before durable enqueue. Builds using the introduced-text profile still require compatible secure peers. Unknown-sender admission metadata commits with the inbox and receipt. Inventory Offer responses use a separate per-claimed-peer burst of 12 with refill of one per second, and a global burst of 20 with the same refill; the existing transfer-admission budgets remain. A mesh greeting's node ID is an unverified routing claim, not a saved-contact proof.

## 0.6.0-alpha link mode and topology reports (D45)

The secure HELLO mode byte is 3. Mode 2 was used up to 0.5.0 and is refused. Envelope and chunk formats are unchanged.

Mesh frame type 7 carries a topology report of at most 192 bytes: version 1, reporter public key 32, sequence u32, created epoch ms u64, relay flag u8, non-sharing link count u8, peer count u8 (0 to 4), then per peer an 8-byte alias and relay flag, a 64-byte Ed25519 signature over `OfflineMesh/Topology/v1` followed by all preceding bytes, and an unsigned TTL u8 (1 or 0). An alias is the first 8 bytes of SHA-256 of the reporter key. The key is created per mesh session and is not the identity key.

A sharing phone sends at most one report per 30 s. A receiver requires a timestamp within 5 minutes of its clock, a higher sequence than last seen, 20 s between reports of one alias, and a global budget of 10 with one more every 2 s. It keeps at most 32 reporters, marks them stale after 90 s and forgets them after 10 minutes. A sharing receiver passes a TTL 1 report once to its other direct links with TTL 0. Reports are never stored on disk, never acknowledged and never consume message retry budgets. A report is an authenticated claim by a temporary key, not proof of a link.

## 0.6.0-alpha structured content (D46)

Plaintext flag `0x40` marks a structured body of at most 1792 bytes inside an ordinary text envelope, so relays handle it like any text and the recipient returns the usual receipt. Formats and acceptance rules are in [the group design](GROUP_DESIGN.md). Each recipient has its own envelope. A body is refused, and retried by its sender, when the recipient's current group state does not permit it.

## 0.6.0-alpha public channel frames (D47)

Frame 8 is a public offer (item ID 16, channel ID 16), frame 9 a request (item ID 16) and frame 10 an item: links traversed u8 (1 to 4), then at most 1400 signed bytes. They are sent only on greeted secure links, are never stored in the routing journal, receive no commit or receipt and consume no private retry budget. A phone with relaying off offers only items it signed and forwards no topology report (D49). A sender answers each offer once, repeats an unrequested offer no sooner than 60 seconds later and may offer a sent item again after 5 minutes. Item formats, signature context and limits are in [public channels](PUBLIC_CHANNELS.md).

## 0.6.0-alpha review corrections (D51)

No encoding changes. A link acceptance of this phone's own text only pauses direct delivery: after ten minutes without the verified receipt it is retried within the direct limits. Receipts are sent first, then texts not yet accepted, then texts awaiting a receipt, then carried envelopes. A recipient whose receipt was marked accepted sends it again when the sender delivers the message again after 30 seconds. A second copy of a receipt already used is acknowledged and otherwise ignored. A relay keeps a record only until the life the envelope arrived with, plus five minutes. This phone's own envelopes are offered before carried ones.
