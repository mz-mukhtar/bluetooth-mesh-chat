# Security design and threat model

Status: Phase 0 design, not a cryptographic audit. Security gate is Phase 3. Until then, only synthetic lab fixtures are permitted; there must be no UI path for real user messages sent unencrypted. Phase 3 must independently review library/API selection and freeze interoperable wire format. Use established primitives; do not implement elliptic curves, ciphers, AEAD, nonce management or ratchets yourself.

## Trust boundaries and goals

Sender and intended recipient are endpoints. Every other phone, including trusted friends' phones when used as relays, is untrusted for confidentiality and authenticity. An adversary can observe BLE exchanges, relay/copy/modify/drop/replay data, advertise fake peers, spoof claimed identity, flood queues or disconnect. An attacker may obtain a device later. Endpoints with verified keys alone can read text and authenticate origin. No infrastructure trust, no trusted relay, no requirement to pair with every relay.

Non-goals / explicit limits: anonymity or metadata confidentiality, traffic analysis resistance, global identity or real-name proof, guaranteed availability under malicious relays/jamming, compromise of a currently unlocked endpoint, fully tamper-proof hop count, secure deletion guarantees, forward secrecy in static-recipient-key v1. OS controls and endpoint/keyboard accessibility can affect actual confidentiality. This is not a safety-critical service or audited secure communication product.

## Candidate v1 design (D11)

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
- Reject bad signature, tampered headers or ciphertext, replay, unknown sender, forged receipt, oversized frames and inconsistent encoding; atomic inbox/receipt across restart.
- Check persistent key wrapping and backup rules, local at-rest storage, lock/unlock behavior, identity after reinstall; don't clear actual device unless authorized.
- Independent second-agent review plus owner gate; report remaining limitations. No claim this is suitable for sensitive real users without further security audit.
