# Progress and agent handoff

Baseline date: 2026-12-31
Active phase: owner-authorized 0.6.0-alpha sprint (D41) — implementation and host verification complete; phone tests and independent review pending. Phase 1–5 physical and owner gates remain pending.

Repository branch status: `main` contains the linear Phase 0–5 history. Phase 5.1 is being prepared from the uncommitted `message-requests` working tree before consolidation into `main`. Earlier phase checkpoints remain reachable by commit hash; branch consolidation does not change acceptance results.

On 2027-01-01 the owner authorized both milestones from `08c114d` on a new local branch, `phase-2-3-mesh-security`. This exception to sequential gating defers all outstanding Phase 1 phone checks and acceptance. Physical work and ADB are outside this sprint. T01, C for T02/T03, T05, range loss for T06, all three T07 cases and notification Stop for T08 remain due. T04 passed on A/B with owner review pending. All three owner gates remain open.

The owner then authorized combined Phase 4–5 development from `a1c9471` on `phase-4-5-reliability-ux`. The third phone is unavailable. All remaining physical acceptance for Phases 1–5 is deferred. Earlier screen-on A/B evidence remains valid for that build and needs integrated-build regression. No gate is accepted by this authorization.

Phase 1 baseline status: Phase 0 accepted. Phase 1 implementation, independent review, corrective changes and host verification are complete. Transport defects found in the two-device smoke test are corrected and passed the screen-on retest. Offline and locked-screen tests and the owner gate are pending.

| Phase | Implementation | Automated evidence | Physical evidence | Owner gate |
|---|---|---|---|---|
| 0 | Docs and research prepared | Repository consistency checker passed | Not applicable | Accepted 2026-12-31 |
| 1 | Implemented and corrected after review | APK `0.2-lab`, 64 JVM tests, lint and manifest checks passed | `0.2-lab` [screen-on retest passed](../tests/evidence/phase-01-retest-0.2.md); `0.4-5-prototype` [two-device smoke](../tests/evidence/phase-45-two-device-smoke.md) passed direct and offline transfers on A/B; locked and other tests not run | Pending |
| 2 | Router, journal, BLE extension (D27–28) | [78 host tests](../tests/evidence/phase-02-host.md) passed | Deferred | Pending |
| 3 | Encrypted diagnostic mesh, QR pins and receipts (D29–30) | [98 integrated tests and independent source recheck](../tests/evidence/phase-03-host.md) passed | Partial [two-device smoke](../tests/evidence/phase-45-two-device-smoke.md): one-way QR pin only, secure delivery inconclusive | Pending |
| 4 | Software lifecycle checkpoint | [100 JVM tests, build and lint passed](../tests/evidence/phase-04-host.md) | Partial [two-device smoke](../tests/evidence/phase-45-two-device-smoke.md); background and recovery not run; third device unavailable | Pending |
| 5 | Messaging prototype and protected history; [independent findings corrected](../tests/evidence/phase-45-independent-review.md) | [104 integrated JVM tests, build, lint and clean-copy verification passed](../tests/evidence/phase-45-final.md) | Partial [two-device smoke](../tests/evidence/phase-45-two-device-smoke.md); screens opened, defects U1–U6; third device unavailable | Pending |
| 6 | Not started | Not run | Not run | Pending |
| 7 | Not started | Not run | Not run | Pending |
| 8 | Deferred | Not run | Not run | Pending |

## Phase 0 delivered

- Targeted research with primary source links and design implications.
- Scope and requirements; direct-first networking (user clarification), bounded relaying and delayed contact, no internet.
- Proposed Android architecture, v0 wire design, threat model, planned key selection, controls and risks.
- Test matrix, experiment procedure, phase prompts, shared agent contract, local setup and evidence templates.
- Android application placeholder intentionally not implemented. No radio, battery, APK, or security test results.

## Phase 1 handoff — 2026-12-31

- Base commit `1e896ba` with Phase 1 working-tree changes.
- The owner accepted Phase 0, authorized Phase 1, confirmed A/B/C support Android 12+, and requested host-only verification with ADB and phone testing deferred.
- Delivered a Kotlin/Compose lab, a JVM transport port and fake tests, an Android BLE GATT adapter, a visible user-started service, and bounded local diagnostics and lock test controls. Decisions D17–D19 cover the toolchain, wire profile, and locked-test behavior.
- Requirements exercised by this phase are R01, R02, R08, R13, R14 and R17. Host and physical evidence are tracked separately in [the Phase 1 run record](../tests/evidence/phase-01-host.md).
- Run T01–T08 on the approved phones via the [Phase 1 phone procedure](FIELD_TEST_GUIDE.md#phase-1-phone-procedure). Exact device models/API levels, radio behavior, notification and port cleanup, and locked discovery are pending. Phase 2 requires separate owner approval.

## Handoff — one-sided messaging and UI, 0.4-6-prototype

- Date / agent / phase: 2027-01-01, Claude Code, owner-requested change to Phase 3 and 5 behavior (D35–D37).
- Results: secure messaging root cause found (recipient never saved the sender; retry budget defect). Fixed build passed one-sided delivery, the 10-message hold and release, and UI checks on A and B. 109 JVM tests, lint 0 errors. See [the run](../tests/evidence/phase-45-two-device-smoke.md).
- Git state: branch `message-requests`, uncommitted, not pushed.
- Not run: independent review, airplane mode and relay on this build, Ignore, sender limit on devices, background, locked and notification Stop.
- Next recommended action: owner tries the build, then independent review before commit or merge.
- Gate state: no gate accepted.

## Phase 5.1 owner-authorized controlled alpha, 2027-01-01

- The owner authorized custom secure text, full UI polish, About/creator attribution, a data-preserving upgrade on the SM-S938B phone and SM-T733 tablet, and publication of a clearly experimental GitHub prerelease after review. No Phase 6 authorization is implied.
- Independent [source review](../tests/evidence/message-requests-independent-review.md) of the uncommitted 0.4-6 message-request change found atomicity, unverified-link UI, Ignore and control-traffic issues. Phase 5.1 corrected those in source; the committed `1a8cbc2` candidate passed 114 tests. A second [independent release review](../tests/evidence/phase-51-independent-release-review.md) found two high-priority blockers and two medium findings. The corrections passed the full [118-test build and lint run](../tests/evidence/phase-51-host.md).
- Version `0.5.0-alpha` (code 6) uses the existing debug signer. The owner-authorized upgrades of the pre-review candidate on phone A and tablet B kept the same installation and data. Both launched without an observed app crash; the earlier phone check confirmed identity, contact and history. The corrected APK was installed and launched on newly authorized device C (Samsung SM-A165F, API 36). A and B need the corrected build before compatible cross-device testing. The [host and device record](../tests/evidence/phase-51-host.md) distinguishes these checks from acceptance. Direct customized text, relay, background, locked, battery and security acceptance remain separately tracked.

## Handoff — two-device smoke of 0.4-5-prototype

- Date / agent / phase: 2027-01-01, Claude Code, independent physical test of the integrated build.
- Results: install, launch and direct transport passed on A and B, including offline with each device as central. Secure messaging is inconclusive: nothing reached Delivered, and the phone's app data was cleared mid-run. UI defects U1–U6 recorded. See [the run](../tests/evidence/phase-45-two-device-smoke.md).
- Not run: mutual QR verification, queued delivery, persistence, background, locked reception, notification Stop.
- Git state: evidence and these records uncommitted; no source change; nothing pushed.
- Next recommended action: restore the tablet's radios, repeat mutual verification and one secure fixture each way, then decide on the UI defects.
- Gate state: no gate accepted.

## T07 status

Natural-sleep runs decide each case (D22). See the [procedure](FIELD_TEST_GUIDE.md#t07-locked-screen-cases).

| Case | Natural sleep (primary) | Wake-lock assisted (supplementary) |
|---|---|---|
| T07-R locked reception | NOT RUN | Not applicable |
| T07-E existing link | NOT RUN | NOT RUN |
| T07-N new peer discovery | NOT RUN | NOT RUN |

## Handoff — retest of 0.2-lab

- Date / agent / phase: 2027-01-01, Claude Code, Phase 1.
- Results: screen-on regression passed on A and B, including 1 KiB with each device as central and Stop/restart from both sides. See [the retest run](../tests/evidence/phase-01-retest-0.2.md).
- Not run: offline radios (T01), permissions and Bluetooth off (T05), out of range (T06), notification Stop (T08), all T07 cases, device C.
- Git state: corrections and evidence committed as `f26396d` on `phase-1-ble-foundation`; not pushed.
- Next recommended action: T01 and the T07 cases with the owner.
- Gate state: implementation, automated pass and screen-on physical pass; remaining physical tests and owner acceptance pending.

## Handoff — transport corrections after the smoke test

- Date / agent / phase: 2027-01-01, Claude Code, Phase 1.
- Git commit or worktree state: pre-fix checkpoint `681e23d`; corrections uncommitted on top.
- Owner-approved scope: fix the MTU failure, H1, M2 and the reproduced H2; no device operation.
- Changes and decisions: wire version 1 and value sizing (D23), admission on subscription (D24), address memory (D25), service change handling (D26). Build `0.2-lab`.
- Automated results: 64 JVM tests passed, lint 0 errors and 2 warnings. See [the correction record](../tests/evidence/phase-01-transport-fix.md).
- Physical tests of this build: not run.
- Next recommended action: authorize the [regression procedure](FIELD_TEST_GUIDE.md#transport-correction-regression-build-02-lab).
- Gate state: implementation and automated pass; physical failures of `0.1-lab` not yet retested; owner acceptance pending.

## Handoff — two-device smoke test

- Date / agent / phase: 2027-01-01, Claude Code, Phase 1.
- Devices: A SM-T733 (API 34), B SM-S938B (API 37).
- Results: discovery and small transfers work both ways. 1 KiB from the central fails (0/4), and H1, H2 and M2 are confirmed. See [the smoke run](../tests/evidence/phase-01-smoke-two-device.md).
- Not run: offline radios, notification Stop, Bluetooth off, out of range, all T07 cases.
- Next: correct the four defects, then repeat the smoke test.

## Handoff — Device A single-device session

- Date / agent / phase: 2026-12-31, Claude Code, Phase 1.
- Git commit or worktree state: APK from `2753cb0` source; this record is uncommitted on `c94049c`.
- Owner-approved scope: ADB testing on one tablet; removal of the app from its second user account.
- Device: A, Samsung SM-T733, Android 14, API 34.
- Results: install, launch, permissions, GATT server, scan and advertising start, foreground service, wake lock hold and release, and in-app Stop observed on A. See [the run record](../tests/evidence/phase-01-device-a.md).
- Not run: everything needing a peer, all T07 cases, notification Stop, Bluetooth-off handling.
- Next recommended action: add Device B and run the two-device smoke check.
- Gate state: implementation complete and automated pass; physical evidence partial; owner acceptance pending.

## Handoff — Phase 1 corrections after review

- Date / agent / phase: 2026-12-31, Claude Code, Phase 1.
- Git commit or worktree state: branch `phase-1-ble-foundation`; checkpoint `0f96d81`, corrections `2753cb0`, then a documentation commit for D22.
- Owner-approved scope: save the review, checkpoint, fix H3, H4, M1, M3 and M6, document the rest, verify on the workstation only.
- Changes and decisions: locked-test modes and session-based targeting (D20), service start and adapter state handling (D21), tests. `WAKE_LOCK` permission added.
- Requirement IDs: R08, R13, R14, R17.
- Automated results: 49 JVM tests passed, lint 0 errors and 2 warnings, APK signature and permissions checked. See [the corrective run](../tests/evidence/phase-01-corrective.md) and [the review](../tests/evidence/phase-01-independent-review.md).
- Physical tests: not run.
- Known risks: K16–K22 and low findings in the [risk register](RISKS_AND_OPEN_QUESTIONS.md).
- Next recommended action: two-phone smoke check, then the [Phase 1 phone procedure](FIELD_TEST_GUIDE.md#phase-1-phone-procedure), once the owner authorizes installs.
- Gate state: implementation complete and automated pass; physical evidence not run; owner acceptance pending.

## Baseline validation

Organizer check: run `python3 scripts/check_repository.py`. This verifies file presence, local markdown links and key scope terms; not the correctness of protocol implementation. See actual run in tests/evidence/phase-00-baseline.md.

## Handoff entry template (append, newest first)

- Date / agent / phase:
- Git commit or worktree state:
- Owner-approved scope:
- Changes and decisions/ADRs:
- Requirement IDs:
- Automated commands/results:
- Physical test run IDs, device aliases/API and evidence paths (or not run):
- Known defects, risks, unresolved questions:
- Next recommended action:
- Gate state (implementation complete / automated pass / physical pass / owner accepted / blocked):

## Combined sprint • 2027-01-01

- Phase 4–5 branch `phase-4-5-reliability-ux` from `a1c9471`. Implementation checkpoints `fcd7d93` and `1c0b9d2`, independent source review correction `529114c`. The [final host report](../tests/evidence/phase-45-final.md) records 104 passing tests, clean-copy build, APK signature, manifest and backup checks. No physical test was run in this sprint. [All remaining Phase 1–5 phone tests](PHYSICAL_ACCEPTANCE_1_5.md) and owner gates remain open; Phase 6 has not started.

- Codex, branch `phase-2-3-mesh-security` from `08c114d`. Phase 2 checkpoint `11b9111` implements direct-first routing, versioned frames and SQLite persistence. Phase 3 checkpoint `e1c7aee` adds QR pins, encrypted storage, signatures, HPKE and authenticated receipts. Independent source review and recheck covered the corrections in `f57fa3a`.
- R02–R07, R09, R11–R13, R16–R17. Host portions of T09–T25 and the Phase 1 regression suite passed. 98 tests, zero skips, lint zero errors and six warnings, debug APK v2 signature and permissions checked. See [Phase 2](../tests/evidence/phase-02-host.md) and [Phase 3](../tests/evidence/phase-03-host.md) for commands, artifact hash, test details and limitations.
- No ADB, devices, installs or publication in this sprint. K25–K29 remain open. The next gate requires the [three-device procedure](FIELD_TEST_GUIDE.md#combined-03-secure-lab-phone-acceptance), security evidence and owner review. Do not start later phases or use personal messages.

## 0.6.0-alpha sprint start, 2027-01-02

- Owner-approved scope: D41 and D42, requirements R21–R25, tests T48–T68. Branch `sprint-0.6` from `185ffcf`.
- Baseline before changes: `./gradlew :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed with 118 tests, 0 failures, 0 skipped, lint 0 errors and 7 warnings.
- No device was attached. All physical gates remain pending.

## 0.6.0-alpha Milestones A–E, 2027-01-02

- Committed checkpoints on `sprint-0.6`: A contacts `16970af`, B notifications `bbc484b`, C observability `2b951f7`, D private groups `9dccf1d`, E public channels (the commit that adds this entry).
- Milestone E (D47, R25): public channels as designed in [public channels](PUBLIC_CHANNELS.md). Reading the uncommitted code before testing found four defects, all corrected: a late joiner on an open link never received earlier posts; the first-post confirmation left an error on screen; names were capped at 64 bytes instead of 128; a post's unread entry was not committed with the post.
- Automated: `./gradlew :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` with SDK `~/Android/Sdk` passed 175 tests, 0 failures, 0 skipped; lint 0 errors, 7 warnings. `python3 scripts/check_repository.py` passed. Host coverage for T65–T67; the screens and Bluetooth path were not exercised.
- Not run: T68 and all other phone tests. No independent review of A–E. Next: Milestone F. No gate accepted.

## 0.6.0-alpha Milestone F handoff, 2027-01-02

- Git: branch `sprint-0.6`, not merged, not pushed. Integrated audit and version at `ac0c3ca`.
- Audit (D48): fixed a full outbox blocking all incoming messages, "Queued" shown for messages that would never be sent, a refused block clearing history in memory, and a join ignoring a newer publisher list. Unfixed findings are in the [risk register](RISKS_AND_OPEN_QUESTIONS.md).
- Automated: 178 tests passed, lint 0 errors, clean-clone build reproduced. APK hash and signer in [the sprint record](../tests/evidence/sprint-0.6-host.md).
- Not run: installation and every phone test (T55, T59, T64, T68, upgrade from 0.5.0 on a device), screenshots, independent review.
- Next: owner authorizes installs on A, B and C; run T59 first, then T64 and T68; get an independent review before any push or publication.
- Gate state: implementation complete and automated pass; physical evidence not run; no gate accepted.

## 0.6.0-alpha verification, review and single-phone test, 2027-01-02

- Owner-requested audit. Two separate read-only agent reviewers reviewed `852c212`; findings and status in [the review record](../tests/evidence/phase-06-independent-review.md). Decisions D49–D52.
- Load simulation found two capacity defects and one regression in this session's own fix; all corrected with tests.
- One phone (SM-S938B) upgraded in place from 0.5.0 and tested: [device record](../tests/evidence/phase-06-single-device-validation.md).
- Load runs finished so far: 1,000 messages on 2, 5 and 25 simulated phones. Scaling to 100, lossy and changing links and 10,000 messages are not yet recorded.
- The owner asked for the branch to be pushed and merged into `main` on 2027-01-02. No release or tag. No phase gate accepted. Corrections after the review are not re-reviewed.
- Next: two and three phone tests (T59, T64, T68), locked screen, second review.
