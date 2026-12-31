# Bluetooth Mesh Chat — starter repository

**Phase 0 baseline | 2026-12-31 | Working name, not a product brand**

A phone-to-phone, offline-first Android messaging system. Every consenting participant can be a sender, recipient, and relay. Direct Bluetooth delivery is preferred whenever possible; otherwise nearby participating devices forward opaque encrypted envelopes, including through changing/disconnected networks. No internet, SIM, cloud backend or fixed access point is required for runtime messaging.

## Start here

1. Read [AGENTS.md](AGENTS.md) (all contributors) and [CLAUDE.md](CLAUDE.md) (Claude Code entry point).
2. Read [PROJECT_PLAN](docs/PROJECT_PLAN.md), [REQUIREMENTS](docs/REQUIREMENTS.md), [ARCHITECTURE](docs/ARCHITECTURE.md), [RESEARCH](docs/RESEARCH.md), [PROGRESS](docs/PROGRESS.md) and [DECISIONS](docs/DECISIONS.md).
3. Review the protocol, security, test and local setup guides in [docs](docs/INDEX.md).
4. Initialize local Git after extraction and create the baseline commit. Do not publish to a remote without the owner's request.
5. Open the root folder in Codex or Claude Code. Give the agent [Phase 1 prompt](prompts/PHASE_01.md); it must read the governing documents regardless of the wording of any prompt.
6. Review evidence and approve one phase at a time. Do not run both agents against the same working tree simultaneously.

```bash
git init
git add .
git commit -m "Phase 0: establish offline mesh project baseline"
python3 scripts/check_repository.py
```

If Git asks for author information, set your own local Git identity. Windows users may use `py -3 scripts/check_repository.py`. See [LOCAL_SETUP](docs/LOCAL_SETUP.md) for Android tooling and the three-phone test setup.

## Network behavior at a glance

```text
Nearby:           A ─────────── C        (direct, no relay)
Out of range:     A ─── B ──── C        (B forwards; cannot read content)
Temporarily apart: A ─── B   ... later ... B ─── C (store/carry/forward)
No viable path:   queue until reachable or expire; never falsely mark delivered
```

### What this is and isn't

- This is a **documentation-first starter**, not an installable APK or finished Android app. Phase 1 creates the Android project, tests, and builds.
- The target is campus-scale usefulness, not a claim of uninterrupted coverage. Continuous and temporally connected paths, cooperative devices, physical radio conditions and Android policies determine availability.
- The project uses custom app-layer forwarding on BLE, not Bluetooth SIG Mesh interoperability.
- The first milestone uses three real Android phones; no ESP32 yet. Private text only first; future public channels, hardware nodes and additional transports need separate approval.

See [progress](docs/PROGRESS.md) for status, [test plan](docs/TEST_PLAN.md) for gates, [field test guide](docs/FIELD_TEST_GUIDE.md) for reproducible experiments and [prompts](prompts/README.md) for future phase instructions.
