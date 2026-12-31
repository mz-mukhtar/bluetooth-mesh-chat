# Phase 8 task prompt — expansion proposal

Read AGENTS.md; Phase 8 not automatically authorized. After prior field gate, produce options and an ADR, not an unconditional implementation of every idea.

- Possible first: opt-in stationary powered Android phone relay profile with the existing app.
- Possible later: ESP32 BLE GATT relay using vetted ESP-IDF/NimBLE candidate; preserve canonical wire schema, opaque envelopes, caps and no endpoint keys; verify actual model supports role concurrency and storage.
- Optional transport/routing improvements: Wi-Fi Aware only if capability, permissions and comparison justify it; encounter-based or replica-budget routing only after reproducible baselines. Public/group channels or platform expansion need separate requirements and security model.
- Evaluate power, costs, topology, metrics and compatibility; define owner-approved scope, rollback and tests. Do not add internet/cloud requirement or hardware dependency for basic smartphone-to-smartphone communication. Stop after proposal unless explicitly authorized to implement a scoped item.
