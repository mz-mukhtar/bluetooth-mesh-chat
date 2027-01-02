# Security design and threat model

Status: experimental alpha. Physical security inspection and owner gates are pending. D38 permits non-sensitive test text in the secure profile; there must be no UI path for real user messages sent unencrypted, except the visibly public channels of D47. Sections below that describe fixture-only operation or numbered pin slots record earlier phases; [0.6.0-alpha changes](#060-alpha-changes-to-this-design) take precedence. Phase 3 must independently review library/API selection and freeze interoperable wire format. Use established primitives; do not implement elliptic curves, ciphers, AEAD, nonce management or ratchets yourself.

## Trust boundaries and goals

Sender and intended recipient are endpoints. Every other phone, including trusted friends' phones when used as relays, is untrusted for confidentiality and authenticity. An adversary can observe BLE exchanges, relay/copy/modify/drop/replay data, advertise fake peers, spoof claimed identity, flood queues or disconnect. An attacker may obtain a device later. Endpoints with verified keys alone can read text and authenticate origin. No infrastructure trust, no trusted relay, no requirement to pair with every relay.

Non-goals / explicit limits: anonymity or metadata confidentiality, traffic analysis resistance, global identity or real-name proof, guaranteed availability under malicious relays/jamming, compromise of a currently unlocked endpoint, fully tamper-proof hop count, secure deletion guarantees, forward secrecy in static-recipient-key v1. OS controls and endpoint/keyboard accessibility can affect actual confidentiality. This is not a safety-critical service or audited secure communication product.

## Design basis (D11)

1. Generate distinct encryption and signing keypairs with a vetted compatible library, using secure randomness. Candidate Tink Java primitives: RFC 9180 HPKE suite X25519/HKDF-SHA256/AES-GCM (use an officially supported Tink key template; verify API and suite in P3) and an established signature primitive (Ed25519 candidate). Do not manually assemble shared secrets or nonces. Key types are proposals until verified on target Android versions with a pinned dependency; record library license, release, key format and security advisories. Tink hybrid encryption alone does not authenticate the sender.
2. Canonical identity descriptor includes format version, encryption suite/public key, signature suite/public key with explicit length encoding. Routing identity = SHA-256 hash of the canonical descriptor (full 32 bytes, not Android ID, nickname or MAC). App-local alias is a display name, not identity. QR contains only public descriptor, fingerprint and optional nickname; never private keys. Verify QR in person or fingerprint out-of-band, pin exact keys. Verify contact descriptor consistency and checksum/fingerprint; reject unsupported algorithms, unsafe lengths, tampering. Contact changes require explicit re-verification; no auto overwrite or silent trust-on-first-use for private messages.
3. Immutable header (version, type, IDs, createdAt, lifetime, maximum hops, suite) canonical bytes. Encrypt message plaintext (type and payload; receipt fields for receipts) to recipient public encryption key with a domain-separated context using canonical immutable header. Confirm how library exposes authenticated context and binds bytes during P3. Use sign/verify primitive over domain-separated, length-delimited canonical header plus exact ciphertext. Recipient validates known sender signature using pinned signing key, verifies recipient ID/context, decrypts using its private key and checks plaintext schema.
4. Message IDs generated once, deduplicate persisted; if same ID with different immutable digest reject. No encryption/signing on relay; only mutable hop metadata may change. Only signed encrypted receipt from intended recipient referring to exact original ID and immutable digest updates sender to Delivered. Do not sign/decrypt unbounded input. Duplicate receipts safe; receipt generation atomically tied to inbox persistence; no receipt-of-receipt.
5. Public key encryption to static recipient keys allows independent asynchronous messages, but compromise of that private key can reveal archived ciphertext. Do not claim forward secrecy or deniability; signature-based origin authentication does not provide deniability. Improve with established asynchronous prekey/ratchet only after an approved design review, key-distribution plan and migration tests. Never downgrade to plaintext if key is absent.
6. Relays have no private keys of other participants. A relay can inspect opaque routing headers and timing, and could derive or correlate routing IDs if public descriptors are known. A claimed peer ID is not a verified identity for access control. Signature rejection at endpoint is essential; relays generally lack pinned sender keys, so resource containment (not trust in signatures) is their primary defense against floods. Do not claim anonymity.

## Key management / local privacy

- Android Keystore protects wrapping/storage keys. For library keysets, use approved Android storage integration or authenticated encryption with a non-exportable wrapping key; check actual hardware-backed status. Never export secret keysets, commit them, or assert hardware-backed X25519/Ed25519 support without testing. No hard-coded private test keys in app builds.
- Need decrypt after first unlock for background reception unless user chooses stronger authentication that pauses decryption. Test actual locked behavior and explain compromise; explicit separate stronger lock policy may be future optional feature. Before first unlock after reboot, wait for unlock; no secret storage in device-protected direct boot by default.
- Exclude keys, contact graph, plaintext messages, and identity from cloud/automatic backup and unintended transfer where supported. Configure backup/data extraction rules and verify target-level behavior. Local history and endpoint outbox encrypted at rest via reviewed implementation; Room by itself is not a database encryption guarantee. Relay store holds ciphertext only, with routing metadata. Encryption-at-rest implementation and recovery/key invalidation tests are P3 gate.
- Reinstall/data clear may create new identity; tell user contacts need re-verification and queued old ciphertext may become inaccessible. No recovery service or key export in MVP. Agent must not reset owner app data without permission.
- Foreground notification is generic (mesh active), no message text or contact name by default. No plaintext, full contact ID, key material, QR data, MAC, raw frames, location or participant names in logs/exports. No telemetry/cloud analytics. Export only explicitly selected redacted metrics; raw private capture never committed.
- Lab builds use synthetic test aliases and fixtures. Separate lab+secure mode clearly in UI/build configuration and reject cross-mode frames. Distribution only after security gate and explicit approval.

## Threats, mitigations, limits

| Threat | Control | Residual limitation |
|---|---|---|
| Passive capture or curious relay | Endpoint encryption, no relay plaintext | Metadata and participation visible |
| Impersonation/contact substitution | In-person QR or out-of-band fingerprint, pinned distinct keys, signatures | Users may verify wrong person; names not identity |
| Ciphertext/header modification | Authenticated encryption context + signature; strict parser | Mutable hop fields can be lied about |
| Replay | Persisted message ID/digest ledger, expiry, idempotent inbox and receipt verification | Offline clock manipulation or saturated queues affect availability |
| Fake ACK | Separate link commit vs signed endpoint receipt, verify destination and original ID/digest | Link receiver may claim persistence and discard data; no endpoint claim |
| Abuse/flood/Sybil | Global/per-peer byte, rate, storage, reassembly and concurrency caps; timeout/backoff; user relay toggle | IDs can rotate; availability not guaranteed |
| Lost or compromised endpoint | Keystore-protected secrets, encrypted local history, no cloud backup | Unlocked/compromised endpoint can read messages; static-key past ciphertext risk |
| Rogue BLE advertisements | Fixed service filter, strict HELLO/version, limits and timeout | Advertisement is not authentication; participation observable |
| Debug leak | Synthetic fixtures, redacted structured events, opt-in export | Operator must review before sharing |
| Dependency compromise | Pin versions, review upstream/license/advisories, Gradle verification/lock strategy | No claim of formal audit |

## Phase 3 acceptance tasks

- Write concrete envelope format and canonical test vectors; cross-instance interoperability; verify library support and dependency graph. Verify context/header binding and signing input uniqueness with negative tests.
- QR contacts offline; wrong key and changed key fail closed; encrypted text sent A→B→C; on B inspect stored data and redacted logs to ensure plaintext/key absent; no ability to decrypt with B's key.
- Reject bad signature, tampered headers or ciphertext, replay, unknown sender outside the D35 rules, forged receipt, oversized frames and inconsistent encoding; atomic inbox/receipt across restart.
- Check persistent key wrapping and backup rules, local at-rest storage, lock/unlock behavior, identity after reinstall; don't clear actual device unless authorized.
- Independent second-agent review plus owner gate; report remaining limitations. No claim this is suitable for sensitive real users without further security audit.

## Implemented v1 secure profile

The Phase 5 development interface enforces a fixed synthetic message at the secure service boundary. A draft with other content cannot call the router. Host tests can still exercise arbitrary synthetic Unicode and length boundaries through the protocol API. Decrypted history appears only in process memory and the protected local archive. The archive duplicates endpoint history under record-specific AEAD and is capped at 256. Clearing it preserves message IDs and replay protection. The QR panel and conversation UI expose the full public fingerprint for explicit comparison. Replacing a verified key clears its local alias and suspends queued messages to the old identity. Earlier relayed copies remain possible until expiry.

Local contact and history edits remain available without Bluetooth permission or an active mesh. They use the same serialized Keystore and encrypted SQLite path. QR verification clears the scanned candidate only after a successful durable pin. A failed storage transaction stops the active secure actor instead of continuing with a changed in-memory pin.

The secure session accepts only HELLO mode 2. The service exposes a fixed 12-byte synthetic fixture and four numbered pin slots. An explicitly separate mode runs Phase 1 fixtures. Routing fixtures with clear bodies exist in test sources. Link and mesh greetings are unverified. Advertisements omit the device identity. Peers learn a persistent routing identifier during mesh greeting and can correlate it across sessions.

### Keys and identity

- Tink Android 1.24.0 generates independent no-prefix X25519 HPKE and Ed25519 keysets. Use Tink HybridEncrypt/HybridDecrypt with DHKEM_X25519_HKDF_SHA256, HKDF_SHA256 and AES_256_GCM. PublicKeySign/PublicKeyVerify use raw Ed25519 signatures. The exact API choices were compiled and exercised on the host. Android execution remains due. [Hybrid encryption](https://developers.google.com/tink/hybrid), [key types](https://developers.google.com/tink/supported-key-types), [signatures](https://developers.google.com/tink/digital-signature), [Java and Android setup](https://developers.google.com/tink/setup/java).
- Descriptor = 01 01 20 (version, encryption suite, byte length), raw 32-byte X25519 public key, 01 20 (signature suite, byte length), raw 32-byte Ed25519 public key. Routing ID = SHA-256(descriptor). QR is ASCII `OM1.` + unpadded base64url(descriptor || ID), exactly 139 characters. Reconstruct and compare the complete encoding. Public keys use typed library constructors. A library encryption probe checks recipient key usability. No generic keyset import from QR.
- The digest detects corruption. In-person verification binds the full 64-hex-digit fingerprint to the intended device. Scan in each direction. Replacing a slot requires explicit re-verification and a matching prior pin. No automatic mapping of old ciphertext to new keys. Existing envelopes retain the original destination. Replacing a pin suspends outstanding local sends for that identity, including unfulfilled inventory offers. Already transmitted copies may remain on other phones. Prior signatures fail verification after replacement. No recovery after loss of private keys.

### Authenticated data

Use the exact header H from [the mesh profile](MESH_PROTOCOL.md#implemented-mesh-profile-v1-d27). HPKE plaintext is the kind byte followed by a 48-byte receipt, or for a text the kind byte with its high bit set, the sender's 69-byte descriptor, then valid UTF-8 (1–1024 bytes). A text without the high bit is accepted only from a saved contact. Context is ASCII `OfflineMesh/HPKE/v1` || H. Sign ASCII `OfflineMesh/Signature/v1` || u16be(100) || H || u16be(ciphertext length) || ciphertext. No terminators. Verify with the pinned origin key before decryption. For an unsaved sender (D35), decrypt first, require SHA-256 of the carried descriptor to equal the header origin, then verify the signature with that key before accepting anything. Receipts are accepted only from saved contacts. Verify the inner kind, schema, and for receipts the reversed endpoints, undelivered live text ID and digest. Commit the delivered flag and receipt replay marker together. All randomness for keys, HPKE and message IDs comes from Tink or SecureRandom.

Reference vector in SecurityTest uses ID bytes 00…0f, origin 11 repeated 32 times, destination 22 repeated 32 times (hex), creation 1000 ms, lifetime 86400000, budget 6, secure text. For signing-input encoding only use stand-in ciphertext 010203. SHA-256 digests are:

| Bytes | Digest |
|---|---|
| H | `65ad3c21b583d8e02e842956f6f8ec0540de55945e9e0fb6f3720c738b48cc22` |
| Context | `b8b45018ad5056de7cabd1e35c18a550dfef147741944de39809f73be8ee36fe` |
| Signing input | `1309832007b37983630f627b11262bba09efb16f6e9a112b91f4c74f68496b58` |

### Unsaved senders (D35)

A valid signature from an unsaved sender proves that the holder of one key wrote the text. It does not show who that is. Anyone who has a recipient's public QR can create identities and write to them. Limits: 8 unsaved senders, 10 messages each, stored encrypted with the other records. Ignoring a sender frees the slot and hides the messages; it does not block the sender. Removing a saved contact, or replacing its key, no longer stops texts from the old key: they arrive labeled as not in contacts. There was no block list until 0.6.0-alpha (D43).

### Storage and limits

Tink AndroidKeystoreKmsClient supplies an Android Keystore wrapping AEAD. TinkProtoKeysetFormat encrypts each keyset with purpose-specific associated data. A separate Tink AES256_GCM keyset encrypts pin records, history, replay/queue records and clock with record-specific associated data. SQLite indexes expose random message IDs, record sizes, presence and ordering. The database lives in credential-protected noBackupFilesDir. Backup is disabled and extraction rules exclude app data. A missing or unreadable initialized keyset halts the mesh. No authentication prompt is required after first unlock. Software key material and endpoint contents exist in process memory while in use. Hardware backing, OEM transfer behavior, screen lock and invalidation require device verification. [Android Keystore](https://developer.android.com/privacy-and-security/keystore), [backup controls](https://developer.android.com/identity/data/autobackup), [Tink key management](https://developers.google.com/tink/key-management-overview).

History is bounded in protected local storage. Relays retain encrypted bodies only. Signatures expose transferable evidence of origin, headers expose metadata and static recipient keys provide **no forward secrecy**. Later compromise may expose previously captured traffic. The owner authorized a controlled, non-sensitive experimental alpha and debug APK prerelease. This is not security acceptance or permission to claim production readiness.

### Phase 5.1 reviewed changes

The secure chat path accepts nonblank, well-formed UTF-8 up to 1024 bytes and does not trim or log plaintext. It still uses Tink HPKE and Ed25519; insecure lab frames remain in a distinct profile. Durable encrypted enqueue must succeed before UI clears the draft. Unknown-sender admission stages the request counter; `SqlJournal` atomically writes that counter with the inbox and authenticated receipt. A failed transaction leaves neither durable nor in-memory admission. Ignore removes that sender's archived plaintext while keeping the message replay ledger. It is not a block action; a receipt already sealed for an accepted message remains eligible for delivery after Ignore. Inbound Offer replies have a bounded control budget. Mesh HELLO is not signed; the live UI treats its node ID and relay flag as unverified claims and never equates them to a pinned contact. A malicious nearby peer can still misdirect or stall routing; confidentiality and recipient receipt checks remain independent of that claim. The UI keys conversation rows by complete immutable IDs to avoid collisions in attacker-controlled message IDs. Compatible secure builds are required because older builds reject introduced text. The public test artifact is debug-signed and debuggable, with static recipient keys and pending physical security checks; testers must avoid sensitive conversations.

### Dependency review • 2027-01-01

Pinned Maven artifacts and POM licenses checked. Tink Android 1.24.0 and ZXing core 3.6.0 use Apache-2.0. Their upstream advisory pages listed no published advisories during this review. This check covers those project feeds and leaves ongoing and transitive review open. CameraX camera2/lifecycle/view 1.4.2 (Apache-2.0) support in-process preview and analysis, with optional camera permission. The QR decoder receives the luminance plane locally. Robolectric 4.18.1 is test-only. [Tink releases](https://github.com/tink-crypto/tink-java/releases), [Tink advisories](https://github.com/tink-crypto/tink-java/security/advisories), [ZXing releases](https://github.com/zxing/zxing/releases), [ZXing license](https://github.com/zxing/zxing/blob/master/LICENSE), [ZXing advisories](https://github.com/zxing/zxing/security/advisories), [CameraX](https://developer.android.com/jetpack/androidx/releases/camera), [Robolectric](https://github.com/robolectric/robolectric/releases).

## Identity card version 2 (0.6.0-alpha)

The QR text is `OM2.` plus canonical unpadded base64url of: version byte 2, the 69-byte public descriptor, the 32-byte routing ID, a u32 profile revision, a u8 name length, up to 128 UTF-8 bytes of name, and a raw Ed25519 signature over `OfflineMesh/IdentityCard/v2` followed by all preceding bytes. The signature proves control of that identity key. It does not prove a real name, and the fingerprint comparison remains the verification step. Names reject control and direction-override characters. Unsigned `OM1.` codes still scan and carry no name. A text may carry the sender's name and revision inside its signed, encrypted body (plaintext flag 0x20); a recipient applies a newer revision only to a saved contact, and a local alias always takes precedence.

Blocking is by cryptographic identity: transfers from it are rejected, no request or receipt is created, and queued messages to it pause. It does not stop someone who creates a new identity; the limits of 8 unsaved senders and 10 messages each still bound that.

## 0.6.0-alpha changes to this design

- The secure greeting mode byte is 3 (D45). Contacts are encrypted identity-keyed records, capped at 256, with blocking by identity (D43). Numbered slots are gone.
- Group content is one endpoint-encrypted envelope per recipient; membership is signed by the owner; there is no group key. A member removed from a group keeps what it already received ([group design](GROUP_DESIGN.md)).
- Public channel content is signed and **not encrypted**, under its own signature context and frame types ([public channels](PUBLIC_CHANNELS.md)). A phone passes on posts of channels it joined even with relaying off.
- Notifications carry no name or text unless the user turns previews on; the lock-screen version stays generic (D44).
- Topology reports are off by default, use a per-session key and are unverified claims (D45).
- No new permission, dependency, network or location use. The in-person QR fingerprint comparison remains the only verification of who a key belongs to.
- No independent security review of the 0.6 changes has been performed.
