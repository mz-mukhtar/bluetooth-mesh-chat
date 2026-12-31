# Phase 2 task prompt — direct-first forwarding and store/carry/forward

Read AGENTS.md and all governing docs, then confirm Phase 1 automated and physical results/owner acceptance. Scope R02–R05, R09, R12/R16 and T09–T17. No secure private data until Phase 3; synthetic mode only.

1. Freeze bounded logical framing, HELLO, inventory/request/envelope/link commit/response encodings in MESH_PROTOCOL.md and byte fixtures. Review collision, IDs, clock/expiry and resource caps. Avoid plaintext user UI.
2. Implement transport-independent router, persistent Room queue/ledger with atomic insert/dedup, seen digest, best lower-hop copy policy without refreshing expiry, peer cooldown/attempt cap, relay opt-in and expiry cleanup. Add fake clock and deterministic simulation interfaces.
3. **Direct recipient READY = preferred**. If direct fails/unavailable, give eligible relays a chance; if no path, keep for future encounter. No central server or route assumptions. Bound flooding/peer transfer; never forward more than budget or falsely acknowledge stored data. Explicit endpoint lab receipt and distinction from GATT/link ACK.
4. Implement bounded encounter inventory, exact dedup and request, duplicate link handling, retries with backoff and safe disconnect/restart. Test queue pressure and cyclic topology; no unbounded cache or retry loops. Keep UI diagnostic.
5. Run deterministic tests, then physical A/C direct with B available, forced A-B-C (A-C unavailable confirmed plus B-off negative control), and delayed A-B then B-C where A/C never directly link; exact actual hop evidence and test IDs. See FIELD_TEST_GUIDE.md. No security claim in lab mode.
6. Update docs/evidence/progress and stop. If physical isolation inconclusive or tests blocked, report and await owner. Do not implement encryption, chat UI or Phase 4.
