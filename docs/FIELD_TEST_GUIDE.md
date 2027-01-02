# Reproducible physical field testing

The [consolidated Phase 1–5 acceptance matrix](PHYSICAL_ACCEPTANCE_1_5.md) lists every deferred physical test, device count, controls, criteria, evidence and duration for the integrated build. Follow it when a third consenting device is available and the owner authorizes installation and ADB.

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
5. **T07.** Follow the three [locked-screen cases](#t07-locked-screen-cases)
   below. Record each case separately.
6. **T08.** Stop from the app, then repeat with Stop in the foreground
   notification. Confirm the notification is removed and the other phone loses
   the connection. Keep observing past the reconnect window and confirm the
   stopped phone does not reappear until a user enables the lab again.

### T07 locked-screen cases

Natural-sleep runs decide the result (D22). Wake-lock assisted runs are extra
diagnostics and never turn a failed or inconclusive case into a pass.

**Setup for every case**

- With the device owner's permission, use a secure screen lock that engages when
  the screen turns off and is not held open by Extend Unlock or similar. Without
  it, slots are skipped and lines carry no lock label.
- Disconnect USB and chargers from any phone under test.
- Note the clock time when each lab is enabled. Event lines show seconds since
  that moment.
- Run 10–15 minutes locked, in both directions, with at least five attempted
  transfers per direction.
- Capture events before stopping or restarting a lab. Events are memory-only.

**T07-R, locked reception.** Make both phones Ready, then lock only the
receiver. Keep the sender unlocked with the lab open. Wait at least two minutes,
then send the multi-fragment fixture by hand about every two minutes, waiting
for acceptance each time. No test timer is involved. Record `Rx` lines and their
lock label on the receiver, and acceptance with its milliseconds on the sender.
The app records CPU sleep only for an armed run, so this case shows a locked,
unplugged receiver without proving that its CPU had suspended.

**T07-E, existing link.** Make both phones Ready, arm
**Locked test · natural sleep** for the peer on the sender, and lock both phones
within two minutes. The sender has five slots at two-minute intervals.

**T07-N, new peer discovery.** Start both labs out of range with no Ready peer.
Arm **Next peer test · natural sleep** on the sender, lock both, then bring the
phones near before the first slot. Judge discovery from the `Service seen` and
`Ready` lines, which do not depend on the test timer. Record the role on the
`Ready` line: central scanned and connected, peripheral was found. Also record
one encounter that starts after at least five minutes locked, since a freshly
locked phone may not have suspended. Restart both labs before each repeat.

**Reading a run**

Every slot line in E and N shows the CPU sleep time since arming. Report it. A
natural run showing 0 s asleep covers a locked screen, not a suspended CPU.
After unlocking, keep the lab open until `Locked test finished` appears. A
pending timer may need up to two more minutes awake before it reports.

| What the events show | Class | Counts as a transfer attempt |
|---|---|---|
| `Locked slot N missed · timer ran … late` | Test scheduling miss | No |
| Slot with no line because the run had not reached it | Test scheduling miss | No |
| `skipped · phone was awake or unlocked` | Invalid slot (procedure) | No |
| `skipped · no ready link`, peer not yet brought near | Invalid slot (procedure) | No |
| `skipped · no ready link`, peer in range with its lab running | Communication failure: record disconnect and error lines from both phones | No, report separately |
| `Tx attempt #n` then `Tx #n skipped` | Communication failure: link gone or earlier fixture unanswered | Yes, failed |
| `Tx attempt #n`, then `Lab link accepted #n` | Success | Yes |
| `Tx attempt #n`, receiver has `Rx #n`, sender has no acceptance | Communication failure on the return path | Yes, failed |
| `Tx attempt #n`, neither acceptance nor `Rx #n` | Communication failure on the forward path | Yes, failed |

For each case and direction record attempts, successes, communication failures,
scheduling misses, invalid slots and CPU sleep time. The result is:

- **FAIL** if a communication failure occurred, or, in N, if the phones were in
  range with labs running and no `Ready` line with the lock label appeared
  before they were unlocked.
- **INCONCLUSIVE** if there were no communication failures but fewer than five
  attempts, for example because slots were missed. Repeat the run.
- **PASS** candidate if there were at least five attempts and all succeeded, and
  in N discovery also happened while locked.

The test plan sets no pass ratio for the lock run, so failing a case on a single
communication failure is a proposed rule until the owner confirms it. The owner
reviews the recorded counts and accepts or rejects each case.

**Supplementary assisted runs.** Repeat E or N with the wake-lock assisted
button and label the results as such. A slot missed in natural sleep but sent
successfully when assisted points to scheduling. A failure in both points to
Bluetooth or the app.

## Transport correction regression (build 0.2-lab)

Run this before any T07 case. Install the same APK on A and B with
`adb install --user current`, because version 1 does not talk to `0.1-lab`.
Screen on, both unlocked, nobody else touching them. Record each step as pass or
fail with the event lines.

| Step | Action | Pass |
|---|---|---|
| 1 | Start A, then B. Wait 60 s | One Ready peer each; the card shows `chunk 180`; no `wait_cccd` |
| 2 | Send 20 fixtures each way, at least 8 of them 1 KiB from the central | All received once and acknowledged; no `status 4`, no disconnect |
| 3 | Keep linked 3 min with a fixture every 30 s | No disconnect; at most one `Closed duplicate link` per device |
| 4 | Stop the peripheral-role lab | The central drops the peer within 10 s, with `Peer GATT service changed` |
| 5 | Start it again | One Ready peer each within 30 s; no stale second card; send 1 KiB each way |
| 6 | Stop the central-role lab, then start it | The peripheral drops the peer within 10 s; reconnects as in step 5 |
| 7 | Restart until the other device is central, then repeat step 2's 1 KiB sends | Same result with roles reversed |
| 8 | With permission, airplane mode with Bluetooth on; repeat steps 1 and 2 | Same result with Wi-Fi and mobile data off (T01) |
| 9 | With permission, Bluetooth off then on on one device | Lab stops and releases; restart reconnects |
| 10 | Tap Stop in the notification on each device | Service and notification gone; the other drops the peer |

If step 2 fails at `chunk 180`, record the reported MTUs on both ends and stop.
Raising the cap later needs the same steps at the new value.

## Combined 0.3 secure lab phone acceptance

This is a procedure for a later owner-authorized run. Use only consenting A, B and C, the same APK hash, clocks within a few seconds and synthetic fixtures. Record model, API, roles, airplane mode with only Bluetooth enabled, permission state, build, power, times and redacted events using the [template](../tests/evidence/TEMPLATE.md). Keep fingerprints, QR images, personal identifiers, raw rows and keys out of evidence. The diagnostic tag is a truncated hash for correlating a small run.

1. **Deferred P1.** Select Enable insecure direct lab on each phone and use the Phase 1 procedure above. Record T01, C installation and roles T02/T03, T05, range loss T06, T07-R/E/N (natural primary) and notification Stop T08 separately. Recheck T04 on the new build. Stop all labs before switching modes.
2. **T18–T19.** Start encrypted mesh with relay off on A and C. Show A's QR. On C use Contacts, Scan QR (builds before 0.6: choose a free numbered slot), scan, compare every fingerprint group in person and explicitly pin. Reverse roles. Verify pins survive Stop and restart. On a disposable slot test wrong QR, cancel replacement and confirm the previous pin survives. Grant camera access only for the scan. Keep B unpinned. Mismatched legacy mode must fail to establish a secure session.
3. **T09.** Wait for Mesh ready on both ends, choose the pinned contact and send the encrypted fixture. Record the same tag at sender and recipient, hop 1 and the sender's verified delivery. Run 20 each way at least six seconds apart and measure the 15-second window per send. Repeat with B running encrypted mesh + relay. Check B has no new copy for these tags.
4. **T10–T11/T16.** Use Scenario B isolation with A and C unable to connect. Run B-off and B-relay-off controls before enabling the relay. Confirm queued or unconfirmed at A. Start B with relay enabled. Verify both B links, hop 1 store at B, outgoing hop 2 and single inbox commit at C. Observe return receipt and verified delivery at A. Run 20 unique sends per direction, one direction at a time, at least six seconds apart, 30-second deadline per send. Disable B again for the final negative control. Record any unexpectedly direct trial as inconclusive. For link loss interrupt a direct send and observe fallback after the bounded timeout. Distinguish a duplicate event from a fresh inbox commit.
5. **T12/T15.** Use Scenario C with ten fixtures. Check B stores them and A remains unconfirmed. Stop B, move away from A, restart B with relay on near C, then return B to A for receipts. Record storage and reconnection, waiting time and active transfer time separately. Check ten unique commits and confirmations. Test expiry with the 24-hour profile or record as pending. Short lifetimes in JVM tests require no phone clock changes.
6. **T20–T25.** Reopen endpoint and relay after authorized process interruption. Verify stable fingerprints and pins, queue and inbox persistence, first-unlock requirements and key loss on disposable state only. Inspect B's authorized local storage and diagnostics for absence of fixture body and endpoint keys. Inspect backup/transfer exclusions, lock screen notification, stop and restart. Record inspection method and redacted result. Apply the [test thresholds](TEST_PLAN.md) and request owner review of each gate.

## 0.6.0-alpha three-phone route proof (T59)

Not run. Use three consenting phones with the same 0.6.0-alpha APK (record its SHA-256, model and API of each). Earlier reports name A = Samsung SM-T733, B = SM-S938B, C = SM-A165F; confirm before use. Use synthetic text such as `T59-3 A to C 14:05`. Builds up to 0.5.0 refuse to link with 0.6 builds.

**Setup.** On each phone set a display name, then scan the other two identity cards in person (Contacts, Scan QR). B does not need to be a contact of A or C for relaying. Note each phone's own pseudonym shown on the Mesh tab ("This phone appears to others as …"). Every message has a reference (tap it) that is the same on all phones that handle it.

**Proof of isolation.** A hop count alone is not proof. A forced-relay run is valid only if A's and C's Mesh tabs never list the other's pseudonym as directly connected during the run. Screenshot both before and after. If they do, the run is inconclusive: increase distance or add an obstacle and repeat.

1. **Direct.** A and C close together, B present with relay off. Send A to C. Expect: A's message info shows a send attempt to C's pseudonym, "stored it", a verified receipt over one reported link, path "This phone → C". C shows "Direct · one link reported".
2. **Negative control.** Separate A and C until neither lists the other. Stop B's mesh. Send A to C and wait two minutes. Expect: not Delivered, no arrival on C.
3. **Forced relay.** Keep A and C apart. Start B with relay on, between them. Confirm B lists both pseudonyms and A and C list only B. Send a new A to C message. Expect: B's Mesh tab lists the reference under recent route events with "carried", "offered" and "link accepted"; C shows it once as "Relayed · 2 links reported"; A shows Delivered with "a relay took it".
4. **Reverse.** Same positions, C to A, same expectations.
5. **Store, carry and forward.** Stop C's mesh. With A and B linked, send A to C and confirm B recorded "carried". Move B away from A to C (or stop A's mesh), start C. Expect: C receives it once while A was never linked to C. Bring B back to A and record when A shows Delivered.

For each step record: pass, fail or inconclusive; reference; times; screenshots of the three Mesh tabs and message info with names cropped. Then check alerts: lock C before one send and confirm the lock screen shows no name or text (T55).

**Optional network reports.** Turn on Settings, Share network reports on all three. Within a minute A's map should show C as a dashed, reported node through B. Turn it off afterwards.

## 0.6.0-alpha three-phone public channel check (T68)

Not run. Use the T59 phones and build, and synthetic text only.

1. On A, create an announcement channel from Chats, Public. On C, scan its code from the channel's Details screen. Do not join on B.
2. **Direct.** With A and C linked, post from A and confirm the PUBLIC warning appears first. Expect the post on C, an unread count and no notification until C turns it on for the channel.
3. **Carried.** Isolate A and C as in T59 step 3, with B relaying and **Carry public channels** off. Post from A, wait two minutes and expect nothing on C. Turn carrying on at B and expect the post within two minutes, marked with 2 reported links. B's Chats must show no channel.
4. **Publisher rule.** C has no composer in the announcement channel. Repeat in a discussion channel and confirm both phones can post.
5. **Join while connected.** With A and C linked, have A post before C joins a second channel. Join on C and expect the post within two minutes without restarting the mesh.

Record pass, fail or inconclusive, times and screenshots with names cropped.
