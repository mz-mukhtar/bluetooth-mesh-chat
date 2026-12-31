# Risks and open questions

Status as of Phase 0: open unless noted. Impact estimates are engineering judgment, not measured performance.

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

## Owner confirmations

1. Confirm Phase 0 baseline and direct-first behavior (direct-first clarified by owner). Name is working title. Product name and owned package namespace remain open.
2. Provide the Android version/API and models of A, B and C (aliases in evidence). Proposed minSdk31 contingent on them. No assumption about availability or physical test results.
3. Confirm whether initial target is internal research/debug APK only; baseline assumes yes, no store or public distribution.
4. Confirm/review proposed HPKE + signature MVP security approach and no forward secrecy before P3 implementation; no real messages before that gate.
5. Confirm trial participation, local rules/authorization and test locations before campus trial, and realistic delivery latency/power targets after initial measurements. No user location is required for development.
6. Confirm later if dedicated relays, group/public channels, or further platform support are desired.

These need not all be resolved before Phase 1. If missing phone inventory, Phase 1 may inspect local tooling and plan, but cannot claim hardware gate. No schedule estimates fixed until scope/first measurements.
