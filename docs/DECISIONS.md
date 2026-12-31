# Decision register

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
