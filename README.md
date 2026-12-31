# Bluetooth Mesh Chat

**Phase 1 Bluetooth Mesh Lab | Android research prototype**

A phone-to-phone, offline-first Android messaging system. Every consenting participant can be a sender, recipient, and relay. Direct Bluetooth delivery is preferred whenever possible; otherwise nearby participating devices forward opaque encrypted envelopes, including through changing/disconnected networks. No internet, SIM, cloud backend or fixed access point is required for runtime messaging.

## Start here

1. Read [AGENTS.md](AGENTS.md) (all contributors) and [CLAUDE.md](CLAUDE.md) (Claude Code entry point).
2. Read [PROJECT_PLAN](docs/PROJECT_PLAN.md), [REQUIREMENTS](docs/REQUIREMENTS.md), [ARCHITECTURE](docs/ARCHITECTURE.md), [RESEARCH](docs/RESEARCH.md), [PROGRESS](docs/PROGRESS.md) and [DECISIONS](docs/DECISIONS.md).
3. Review the protocol, security, test and local setup guides in [docs](docs/INDEX.md).
4. Build the debug APK using [local setup](docs/LOCAL_SETUP.md).
5. Run the [Phase 1 phone procedure](docs/FIELD_TEST_GUIDE.md#phase-1-phone-procedure) and review the evidence before approving the gate.

```bash
python3 scripts/check_repository.py
```

Windows users may use `py -3 scripts/check_repository.py`.

## Planned network behavior

```text
Nearby:           A ─────────── C        (direct, no relay)
Out of range:     A ─── B ──── C        (B forwards; cannot read content)
Temporarily apart: A ─── B   ... later ... B ─── C (store/carry/forward)
No viable path:   queue until reachable or expire; never falsely mark delivered
```

## Current app

Phase 1 provides a Kotlin/Compose diagnostic app for direct synthetic fixtures.
It exposes GATT roles, negotiated MTU, fixture activity and a visible Stop
control. Phone testing is required for screen-off discovery and concurrent roles.

See [progress](docs/PROGRESS.md) for status, [test plan](docs/TEST_PLAN.md) for gates, [field test guide](docs/FIELD_TEST_GUIDE.md) for reproducible experiments and [prompts](prompts/README.md) for future phase instructions.
