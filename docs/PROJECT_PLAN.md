# Project plan

Baseline date: 2026-12-31. Owner: project initiator. Phases are sequential; dates/effort remain estimates to be set after the first radio experiments.

## Objective

Deliver secure offline text communication between two Android phones, directly if reachable or through cooperating relay phones if not. Begin with a deterministic three-device test, then evaluate dense and intermittent campus networks. The system must be useful beyond a campus. No fixed infrastructure is required; optional stationary phones can serve as volunteer relays. No automatic emergency or safety-critical reliability claim.

## Scope boundaries

**MVP:** Android, single-device-per-identity, private text, local contacts/QR verification, local message history, opt-in background relaying, bounded routing and persistent outbox, authenticated delivery receipt, debug diagnostics, offline testing.
**Not MVP:** public campus channels, group chat, file/voice/video calls, iOS, cross-device account sync, internet delivery, Wi-Fi-only transport, ESP32 firmware, production app store release, guaranteed delivery to disconnected devices. Even a campus pilot requires owner approval, consent and security gate.

## Roadmap and phase gates

| Phase | Work and deliverables | Exit gate |
|---|---|---|
| 0 — Research and baseline | Evidence-linked research; architecture; protocol/security drafts; acceptance tests; risk register; agent and local guides | Owner reviews proposed defaults; documentation checker passes. No APK/radio validation promised. |
| 1 — BLE foundation | Native Android project, BLE transport adapter, permission UI, visible foreground service, direct two-way synthetic test transfer, diagnostics, capability inventory; automated fake transport tests | Build/lint/unit tests; P1 physical test IDs T01–T08; direct screen-off smoke T07. If it fails, investigate before routing. |
| 2 — Mesh forwarding | Pure routing engine, persistent queue/ledger, peer scheduler, bounded forwarding, fragment parser, direct-first forwarding, relay diagnostics, fake-network simulation | P2 tests T09–T17 including direct, chain A-B-C with no A-C link, cyclic topology in simulator and time-separated contact. Synthetic only. |
| 3 — Encryption and identity | Dependency review; QR contacts/verification; proven crypto library; encrypted/signed envelopes, authenticated receipts, durable key handling, confidentiality/negative tests | P3 T18–T25; independent review and real relay log/storage inspection. Private-use alpha only after owner acceptance. No security guarantees without review. |
| 4 — Background and reliability | Lifecycle repeat tests, Doze/OEM behavior, queue recovery, retries, power profile, resumable operation, lock-screen privacy | P4 T26–T33; multiple devices, credible screen-off and locked-device evidence; known limitations disclosed. |
| 5 — Messaging UX | Original Compose interface, contacts/conversations, message state indicators, settings, consent controls, accessibility; no public rooms | P5 T34–T38 plus regression; basic UX/accessibility review. |
| 6 — Diagnostics and load | Local metrics and export, per-link observed topology, hops, reasons, bounded aggregate logging, simulated density and losses | P6 T39–T43; reproducible load runs, privacy review, accurate metrics. |
| 7 — Campus field trial | Authorized volunteers, controlled open/corridor/building/mobile routes, direct/relay comparisons, energy baseline, failure analysis | P7 T44–T47; actual measured results, privacy and consent; no broad claims beyond tested scenarios. |
| 8 — Expansion | Separate owner-approved proposals: stationary phone profile, ESP32 interoperable BLE relay, routing improvements, possible Wi-Fi Aware or hardware extensions | A separate ADR, prototype evaluation, cross-platform transport tests, regression and explicit scope approval for each feature. |

Phase 1 includes early screen-off feasibility, Phase 4 is the deeper reliability campaign. Phase 2 is deliberately a synthetic lab protocol milestone; do not invite external users or send real private content until Phase 3 security gate and owner consent. Later improvements must preserve Phase 1–3 invariants.

## Definition of done

- Authorized scope, tests with evidence, and known risks documented.
- Build and test instructions reproducible on owner workstation; no secret or local SDK config committed.
- Phase status reflects real evidence and owner approval; a partial or blocked result is valid, a speculative pass is not.
- Each phase ends in an agent handoff and owner's approval before next phase.
- Performance and target thresholds in the test plan are hypotheses, not guaranteed measurements.

## Agent division of work

Default single implementer per phase; optional second agent reviews an isolated commit for regressions, bugs, missing tests, security and adherence. Owner runs physical-device installation and field testing (or authorizes an agent with local USB access). See AGENTS.md.

## Owner-authorized sprint 0.6.0-alpha (D41, D42)

Outside the phase roadmap: A contacts and identity, B notifications, C network observability, D private groups, E public channels, F integrated review and APK. Requirements R21–R25 and tests T48–T68 apply. Host completion does not accept any phase gate; publication and device installation need separate owner approval.
