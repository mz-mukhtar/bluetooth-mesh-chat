# Reproducible physical field testing

Purpose: prove direct delivery, relay path, and time-separated paths on real phones without needing internet. For Phase 1–2 use synthetic text/bytes (e.g., fixture-0001). After security acceptance, use controlled test-only encrypted content; don't use personal conversations. Obtain consent from owners of all devices.

## Preparation

- Label phones A, B, C and use randomized test aliases; record model, OS/API, app version/commit, service mode, permission states, Bluetooth capability flags, power mode and screen state. Never record IMEI, real device serial/MAC in shared evidence.
- Start tests with sufficient power and comparable radio conditions. Turn airplane mode on, manually enable Bluetooth, verify Wi-Fi/mobile data off; note any USB debugging. Ensure app opt-in mesh active with foreground notification. Clear test queues using only a safe test reset with explicit authorization (never delete owner data).
- Record config caps, fixture payload byte lengths, run ID/time, observer notes, and current local clock skew. Keep separate sender and receiver logs; aggregate redacted events by fixture ID.
- If testing static paths, leave positions fixed and record measured distances/obstacles. Do not infer direct absence solely from distance or walls. Use repeated filtered discovery and actual link attempts/status. Physical isolation or distance is preferable; a test-only blocked link in a simulator is useful but not RF proof.

## Scenario A: direct communication — A↔C

1. With A and C nearby, leave B powered off or mesh disabled for first run. Confirm direct neighbor READY on A and C.
2. Send numbered fixture messages from A to C and reverse; verify C receives once and authentic confirmation returns once (P3+). In P1/2 use lab acknowledgement only.
3. Enable B nearby, repeat; direct link still chosen and no unnecessary relay transport if destination direct is ready. Log link and queue events. If direct unavailable, fallback test separately.

Expected: direct hop count 1, no B required. This is normal user behavior, not an optional extra.

## Scenario B: forced relay — A→B→C

```text
A  <BLE link>  B  <BLE link>  C
A  - - - direct link must be unavailable - - - C
```

1. Place A and C out of actual mutual connectivity while B can reach both. Start with B disabled and confirm a direct message remains queued/unconfirmed over the test observation interval. Record repeated controlled scan/link observations on both A and C, confirming no successful direct connection; ambient BLE conditions can change.
2. Enable B, verify A-B and B-C links via diagnostic events; send 20 unique fixture messages each direction at documented intervals. The actual observed path must include B; direct arrival invalidates that forced-relay trial. Inspect queue persistence and hop count = 2.
3. Disable B again, send distinct message; no false delivery. Re-enable B if authorized and verify pending message can be delivered before expiry. Avoid reusing message IDs.
4. If A and C unexpectedly connect directly despite isolation, report inconclusive and adjust location/spacing; do not mark failed isolation as relay proof. No radio jamming or interfering with other users.

## Scenario C: sequential store/carry/forward

1. Start with only A and B available to each other, C mesh inactive/out of range. Send synthetic message addressed to C. Observe B store/commit, A remains queued/forwarded but not delivered.
2. Move B away from A and then bring B near C; confirm A cannot reach C. B's persisted unexpired envelope transfers to C.
3. Allow reverse encounters for receipt to reach A; measure delivery arrival separately from return receipt delay. Verify exactly one inbox entry, no extra forwarding after origin confirmation where possible.
4. Repeat with deliberate app interruption on B and user-approved resume, and separately with short lab TTL expiration. Expired items should not deliver.

## Scenario D: locked-screen and background

- Existing link and **new discovery** cases are distinct. Keep B locked, send through existing connection; then move previously-unseen C into range while locked B scan/advertises. Repeat roles, including receiver locked, app switched, and battery saver/Doze as separate conditions. For Phase 1 two devices test early.
- Keep service notification present unless user explicitly stops it. Record timestamps, service exits, lock states, peer readiness, queue behavior. Test normally without battery exemption first; if an OEM requires a user-approved setting, document before/after side-by-side instead of treating it as universal.
- In test-specific user-stop/force-stop (explicitly authorized), observe app stopping and no hidden return. Unlock/open app manually if needed to resume legitimate operation. Restore test device settings.
- Collect matched battery baseline (same device, duration, static power state and screen/radio workload) vs relay enabled with same traffic. Use appropriate Android tooling; don't claim accuracy from percentages alone. Monitor heat.

## Campus trial (Phase 7 only)

Conduct only with owner authorization and consenting volunteers. No personal data, location tracking or public chat. Use predefined stationary outdoor, corridor, building obstruction, and mobile encounter scenarios with increasing participant counts where available; note topology and direct link verification. Keep traffic controlled; stop on device overheating, battery concern or user request. Record trial IDs and number of actual participating devices (not total students on campus). No emergency/safety guarantee. Compare direct-only and mesh under equivalent conditions, use anonymized aggregate results. Optional powered stationary phone is normal opt-in node, not required infrastructure.

See TEST_PLAN.md for metrics and provisional thresholds; use ../tests/evidence/TEMPLATE.md and METRICS_TEMPLATE.csv. Do not commit real serials, MACs, coordinates or private logs.

## Phase 1 phone procedure

Before the recorded runs, do a two-phone screen-on smoke check for open risks
K16–K18 in the [risk register](RISKS_AND_OPEN_QUESTIONS.md): wait 30 s after
connecting and look for `wait_cccd` timeouts, stop and restart one lab while
watching the other, keep the link up for 2–3 minutes and count duplicate-link
closes, and turn Bluetooth off and on once.

Use the same [debug APK](LOCAL_SETUP.md) on the three consenting phones.
Record exact OS/API, model, app build, notification permission, power settings
and alias. Use the [run template](../tests/evidence/TEMPLATE.md). Collect sanitized
events before starting the next lab session, which clears the previous events.

1. **T01/T02.** Build, inspect the APK permissions, and install on A/B/C with
   explicit device selection. With only A/B active, set airplane mode and then
   enable Bluetooth with Wi-Fi and mobile data off. Grant Nearby and notification
   access. Enable the lab from the app, confirm its foreground notification, and
   exchange a fixture.
2. **T03.** Record scanner and advertiser availability, GATT roles and actual
   MTU on both phones. Repeat with B/C and A/C as needed to exercise both roles
   on every phone. Run all three lab services together and record observed
   concurrent scanning, advertising, and ready links. Capture partial or
   unsupported combinations explicitly.
3. **T04.** With A/B ready and C stopped, alternate ASCII, Unicode and
   multi-fragment fixtures. Wait for lab acceptance before pressing again on
   that link. Run 20 sends in each direction against the direct threshold in
   the test plan. Compare fixture number, kind, and byte count on both phones.
   Each receive event follows exact byte validation. Compare sender-side
   attempt and acceptance timings and check for duplicates.
4. **T05/T06.** With consent, deny Nearby access, then grant it and begin a
   session. Revoke permissions during a session and separately turn Bluetooth
   off. Record the visible state and whether Android stopped the process.
   Restore settings, explicitly enable again, then move peers out of range and
   back. Record disconnect, resource cleanup, reconnect and any timeout.
5. **T07 existing link.** Set a device screen lock on both participating test
   phones if already authorized. Disconnect USB and chargers, since a powered
   phone may never suspend. With both ready, arm a locked test for a peer on the
   sender and lock both phones within two minutes. Leave them locked for 10–15
   minutes. The sender has five slots at two-minute intervals. Run each
   direction in both modes and report them separately:
   - **Natural sleep:** no wake lock. Each slot line shows the CPU sleep time
     since arming. A missed slot means the timer ran late, not that BLE failed.
     A run showing 0 s asleep says nothing about sleeping behavior.
   - **Wake-lock assisted:** the sender's CPU stays awake, so timed sends can be
     evaluated. The receiver holds no wake lock. This is not evidence that a
     sleeping sender can transmit.

   Also send by hand from an unlocked phone to a locked, sleeping one. After
   unlocking, collect slot lines, fixture/acceptance events and matching
   receiver events. Note display and keyguard state and notification visibility.
6. **T07 new discovery.** Start with no ready peer, both labs active and phones
   physically out of range. Arm a next-peer test on the sender, lock both, then
   bring them near before the first slot. Collect new scan/ready events,
   timestamps, the time since lab start, and at least five locked transfers for
   the case. Repeat with roles reversed and in both modes. If the link drops and
   the same peer returns, later slots use the new link. A peer that restarts its
   lab counts as a new peer and needs a new run.
7. **T08.** Stop from the app, then repeat with Stop in the foreground
   notification. Confirm the notification is removed and the other phone loses
   the connection. Keep observing past the reconnect window and confirm the
   stopped phone does not reappear until a user enables the lab again.
