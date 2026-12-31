# Phase 3 task prompt — identity and secure envelopes

Read AGENTS.md and confirm Phase 2 owner gate. Scope R06/R07/R09/R11/R12, T18–T25. Before coding, review SECURITY_DESIGN.md and MESH_PROTOCOL.md; verify maintained library compatibility, versions, licenses, known advisories and exact APIs. Present any change from D11 for owner approval; never invent crypto or claim forward secrecy.

1. Specify canonical identity descriptor, key format, QR and fingerprint; independent encryption and signing keys. Pin verified public keys; key change requires re-verification; no user phone numbers/server.
2. Implement library-backed per-envelope encryption and signature using authenticated context and canonical immutable fields; no relay decrypt. Version/mode separation; secure mode rejects test lab frames/user plaintext. Library usage and test vectors explicitly documented.
3. Persistent protected keyset and local history using reviewed at-rest mechanism and Android Keystore wrapping where appropriate; backup/extraction rules, key invalidation behavior and no raw keys in logs. Confirm lock-screen constraints after first unlock. Room alone is not encryption.
4. Implement verified recipient delivery receipt linked to original ID/digest and sender/destination; reject fake/wrong/duplicate receipts with idempotent state. No ACK of ACK.
5. Negative tests for malformed keys/QR, wrong recipient, unknown sender, tamper, replay, oversized frames, invalid signature/context, forged receipt. Test B relay can't decrypt or find plaintext in storage/logs, A/C decrypt and verify only with pinned keys. Use controlled test messages.
6. Request independent review and owner acceptance; disclose metadata leakage and static key historical confidentiality limitation. No claim of high-risk secure use or fully audited production release. Record evidence and stop; no future phase.
