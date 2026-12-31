# Phase 4 task prompt — background reliability and energy

Read AGENTS.md; verify Phase 3 gate, scope R04/R08/R14/R15/R17, T26–T33. Revisit Android official docs and device evidence, not stale assumptions.

- Preserve opt-in user-started visible foreground service and filtered scanning; verify type/permissions/notification for target SDK. No hidden startup, battery-policy bypass or automatic resurrection after user stop.
- Implement/test persistent state recovery, reconnection, serialized BLE operations, cancellation and retry/backoff on range loss; protect queues across interruptions and doze/power variations; no hidden unlimited loops.
- Prove multi-hop with B locked, both existing connection and new peer discovery, app switching, C locked after normal unlock, varying API/OEM/battery policies. Test user stops, permission revocation and reboot/resume only with consent and distinct expected behavior.
- Compare matched idle vs mesh energy windows, note duration, sample, temperature/limitations; capture local monotonic and link metrics, no private content. Profile and tune caps with evidence, no universal promises.
- Record support matrix, exact commands and evidence T26–T33, known failures and recovery prompts. Block broad reliability claims if insufficient evidence. Update progress and stop.
