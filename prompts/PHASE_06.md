# Phase 6 task prompt — diagnostics and load evaluation

Read AGENTS.md; verify Phase 5 owner gate; T39–T43, R11/R12/R15/R16. Build local, privacy-preserving observability and deterministic experiments; no cloud dashboard.

- Local observed peer connectivity and event view, measured link RSSI, path correlation, hops, queue status, drop reason, retry, latency and transfer overhead; label inferred relationships and missing data. No participant location, real IDs, payload or keys in logs. Export opt-in sanitized CSV/JSON with cap.
- Establish pure simulator and reproducible config/seeds for direct-only baseline vs existing bounded routing under 3/10/25/50/100 synthetic nodes, line/cycle/dense/partition/mobility/delay/loss and varying traffic/caps. No simulator result described as radio proof.
- Record delivery rate denominator, p50/p95 with sample, overhead and queue memory, stability; compare tuning configurations. Keep default changes traceable via evidence and decisions; propose new routing algorithms instead of silently replacing baseline.
- Stress/fuzz regressions, resource caps under abuse. Update tests/evidence, risks and phase handoff; stop.
