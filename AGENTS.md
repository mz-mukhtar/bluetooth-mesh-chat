# Agent operating contract (Codex, Claude Code, other contributors)

Read this file and the linked documents before planning or changing code. It applies repo-wide. This repository is the durable project memory. A short task prompt never silently overrides its safety, functionality, or acceptance requirements.

## Priority and mandatory read order

1. Explicit current owner instructions, then this file.
2. `docs/REQUIREMENTS.md`, `docs/PROJECT_PLAN.md`, `docs/DECISIONS.md`, `docs/PROGRESS.md`.
3. `docs/ARCHITECTURE.md`, `docs/MESH_PROTOCOL.md`, `docs/SECURITY_DESIGN.md`, `docs/TEST_PLAN.md` and applicable phase prompt.
4. `docs/RESEARCH.md`, `docs/RISKS_AND_OPEN_QUESTIONS.md`, `docs/LOCAL_SETUP.md`, `docs/FIELD_TEST_GUIDE.md`, current code/tests and Git diff.
If the task conflicts with an agreed requirement or requires a significant architectural change, identify the conflict and ask the owner; do not silently expand scope. Minor implementation details may be chosen, explained and documented. Keep this file and CLAUDE.md synchronized in intent.

## Non-negotiables

- Android first; fully offline core. No server, SIM, account service, analytics SDK, internet relay, or runtime cloud API. Do not introduce INTERNET permission for the core app. Build-time dependency downloads are allowed.
- Direct peer delivery first; fallback to bounded multi-hop forwarding. Do not force a relay if recipient is reachable. No route = queue until expiry, not a success.
- Installation only on consenting participating devices. Relay mode must be visible, controllable, stoppable; no covert background behavior or bypass of Android controls.
- Design for screen-off, locked and background operation; validate on actual phones. Never promise operation after force-stop, Bluetooth off, revoked permissions, or OEM process kills.
- Private text confidentiality and authenticity from Phase 3 onward; relays must never decrypt the private payload. Before Phase 3, all lab frames are synthetic test fixtures clearly marked insecure, never real conversations. No production claims, no homemade crypto.
- The owner authorized private groups and local public/announcement channels for the `0.6.0-alpha` sprint (D41). Public content is signed but readable by participating devices, and must never be presented as private. iOS, ESP32 integration, Wi-Fi transport, external connectivity, media transfers, location collection and production release remain excluded unless the owner approves them. Code for clean transport abstraction, not speculative features.
- Bounded queues, input lengths, parser limits, timeouts, deduplication, hop budgets and retry budgets. No infinite flooding, unbounded background loops or raw sensitive logs.
- Do not claim campus-scale performance or reliable range without measurements. No copying third-party product UI or code by default; review licenses before introducing third-party material.
- No destructive git commands, external publication, secret commits, device deletion, permission settings changes or installs on unrelated devices without owner permission. Work only inside the repo. Preserve unrelated owner changes.

## Every phase workflow

1. Inspect the repository and current changes (`git status`, relevant docs). Identify active phase and prior gate state.
2. Provide a short implementation plan mapping work to requirement IDs and test IDs; identify blockers and assumptions. If previous required physical evidence is missing, do not move to the next phase without owner approval.
3. Implement only the authorized phase. Build small, testable modules; keep Android APIs outside pure protocol/routing logic. Use deterministic clocks/random sources in tests and real cryptographic randomness in production.
4. Add tests before/with code. Run applicable checks and record their exact commands, outcomes (pass/fail/blocked/not run), device/API, date, and commit. Do not fabricate physical evidence. Emulators and fakes are not radio proof.
5. Update `docs/PROGRESS.md`, affected docs/ADRs, `docs/DECISIONS.md` for material decisions and `docs/RISKS_AND_OPEN_QUESTIONS.md`. Use the evidence template under tests/evidence.
6. Summarize changed files, build/test output, known issues, device testing steps and approval needed. Stop at the gate. Do not begin a future phase on your own.

## Collaboration between agents

One agent is the implementer for a given task; use the other for independent review/testing in a separate branch/worktree or sequentially after a clean commit. No overlapping file edits. Never assume another agent's unreported work. Use evidence and git diff, not chat memory. A reviewer must not silently refactor. If tests conflict, report the exact reproduction.

## Scope enforcement and completion

`docs/PROGRESS.md` is the source of current phase status. Phase gates distinguish implementation complete, automated tests passed, and physical evidence accepted. No APK or Android project exists at baseline. A green repository checker validates organization only, not Bluetooth behavior. Mark a gate accepted only after owner review.
