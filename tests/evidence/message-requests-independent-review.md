# Independent source review: message requests (0.4-6-prototype)

Date: 2027-01-01. Reviewer: Codex, independently reviewing Claude Code's changes. Scope: local `message-requests` working tree against `main` at `cc8e7d1`; both branches point to that commit and the candidate changes are uncommitted. This is a source and host-test review, with no ADB or device action. The reviewed diff may change after this report.

## Verification and evidence

- Read repository operating contract, security and mesh specifications, progress, and latest `tests/evidence/phase-45-two-device-smoke.md`.
- Ran `env GRADLE_USER_HOME=.gradle/sprint ANDROID_HOME=/home/theguy/Android/Sdk ANDROID_SDK_ROOT=/home/theguy/Android/Sdk ./gradlew --console=plain --offline --rerun-tasks :mesh-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`: PASS, 55 actionable tasks executed; 48 core and 61 app tests, 109 total, no failures or skips. Lint: zero errors, six version warnings. Debug APK assembled.
- Ran `python3 scripts/check_repository.py`: PASS, documentation consistency only. `git diff --check main`: PASS. APK manifest inspection: version `0.4-6-prototype`, min API 31, target 35; no INTERNET, network-state or location permission.
- The latest physical note reports direct encrypted one-sided messaging on two devices: ten incoming requests accepted, eleventh held, then released after contact save. Three-device routing, ignored-sender behavior, request persistence, and locked/background operation were not physically run. No owner acceptance gate is closed.

## Findings

### High — Request counter and accepted message are not atomic

Affected: `mesh-core/src/main/kotlin/org/offlinemesh/core/Router.kt:179-187`; `app/src/main/kotlin/org/offlinemesh/chat/SecureEndpoint.kt:190-195,254-258`; `app/src/main/kotlin/org/offlinemesh/chat/MeshDatabase.kt:83-99`.

Reproduction: with an unknown sender at nine accepted messages, fail or interrupt the journal transaction after `endpoint.admitted()` writes the tenth counter. Reopen storage and retry the same encrypted transfer. The counter is ten, but the inbox and recipient receipt are absent; the request limit rejects that transfer. The settings write and journal write use separate SQLite transactions.

Impact: a valid message can remain undelivered until expiry despite available storage and links. A similar crash can leave the request count ahead of history. Correction: persist request-counter change, inbox entry and receipt together in one SQLite transaction, then update in-memory count only after commit; test injected failure and restart at the tenth request.

### High — Unauthenticated HELLO claim is presented as a verified contact link

Affected: `app/src/main/kotlin/org/offlinemesh/chat/MeshSession.kt:269-276,357-361`; `app/src/main/kotlin/org/offlinemesh/chat/MessengerScreen.kt:161-188`.

Reproduction: connect a participating peer that sends a mesh HELLO claiming a saved contact's public routing ID. The greeting has no signature or challenge. The live map resolves that claimed ID to the saved contact name and saved-contact color, and says it has a direct link. Routing can prefer this claimed direct destination. The attacker cannot decrypt the encrypted payload, but can falsely imply proximity and interfere with availability.

Impact: incorrect trust and reachability presentation, and an avenue to divert or stall direct delivery. Correction: mark link identity as unverified and never display a pinned contact's name/status from HELLO alone; authenticate link identity before using contact-specific UI or direct-recipient assertions. Keep payload encryption and pinning independent of link claims.

### Medium — Ignoring a request does not durably hide its old history

Affected: `app/src/main/kotlin/org/offlinemesh/chat/SecureEndpoint.kt:109-114,272`; `app/src/main/kotlin/org/offlinemesh/chat/MessengerScreen.kt:246-250,388-389,405-413`.

Reproduction: receive messages from an unknown sender, choose Ignore, then receive one new message from the same key. The sender gets a fresh slot and count one; the request screen selects all historical messages by sender ID, including those previously described as hidden. Repeating Ignore also resets the ten-message visible request quota for that sender.

Impact: ignored content reappears and request limits do not bound cumulative retained content per identity (the archive has a separate global bound). Correction: persist a hide watermark or delete that sender's archived plaintext while retaining replay markers; test repeat Ignore, restart and reappearance. If Ignore is intended only to dismiss temporarily, describe it accurately.

### Medium — Inbound offer control traffic is not rate limited

Affected: `mesh-core/src/main/kotlin/org/offlinemesh/core/Router.kt:107-124`; `app/src/main/kotlin/org/offlinemesh/chat/MeshSession.kt:279-310`.

Reproduction: on a greeted opted-in relay link, send many distinct valid Offer frames. Each unknown ID yields Request without calling the per-peer/global token buckets; `MeshSession` transmits each response. The BLE adapter bounds queued callbacks to 64 and links to four, but there is no per-peer control-plane budget. This is a source-level denial-of-service scenario, not a measured radio attack.

Impact: repeated GATT work and battery use from a hostile nearby participant. Correction: rate-limit Offer handling and responses with a bounded per-link/per-peer budget and test refill, overload and recovery. Consider the unauthenticated HELLO identity when choosing rate-limit keys.

### Medium — Mixed secure builds have no capability negotiation

Affected: `docs/MESH_PROTOCOL.md:167-188`; `app/src/main/kotlin/org/offlinemesh/chat/SecureEndpoint.kt:165-183`.

Reproduction: connect 0.4-6 to an earlier secure v1 build. Both use the same secure link mode and wire version, but earlier builds reject the new introduced-text plaintext. Rejections may repeat under the 24-hour direct retry policy. The spec documents incompatibility but no link negotiation handles it.

Impact: users see a usable link but messages cannot be delivered, with avoidable retries. Correction: add an explicit secure capability/version handshake or a new profile version, with migration tests; never downgrade to plaintext.

### Low — Retry text can promise progress after the per-connection cap

Affected: `mesh-core/src/main/kotlin/org/offlinemesh/core/Router.kt:210-222`; `app/src/main/kotlin/org/offlinemesh/chat/MeshSession.kt:55-65`.

Reproduction: exhaust three refused attempts on one stable direct session, then save the sender without dropping the link. `attempt()` returns null for the remainder of that session while the UI says “will retry.” A reconnect re-arms the session budget.

Impact: status wording can mislead users about when recovery occurs. Correction: state that a new connection or eligible retry opportunity is required, or implement a bounded re-arm policy and test it.

### Low — Failed contact verification discards the scan candidate

Affected: `app/src/main/kotlin/org/offlinemesh/chat/MessengerScreen.kt:450-462`.

Reproduction: attempt to save a duplicate, self identity or concurrently changed slot. On rejection, `candidate` is cleared and the user must scan again.

Impact: unnecessary rescan and poor recovery; no automatic trust was observed. Correction: retain candidate on failure and show the validation reason.

## Security and regression conclusions

Unknown sender text is HPKE-encrypted to the recipient, carries a canonical public-key descriptor, checks descriptor hash against header origin, and verifies Ed25519 signature before admission. The request is labelled unproven and is not auto-pinned. Receipts require a saved sender key plus matching original ID, digest and reversed endpoints; duplicate ledger handling remains. The secure chat service still permits only the fixed synthetic fixture; insecure diagnostic frames remain profile-separated. Local journal/history and request descriptors are AEAD-protected and stored in the no-backup area. No plaintext fallback was found. These are code-review conclusions, not a claim of complete security or physical acceptance.

The D36 retry change allows bounded direct attempts after the former eight-attempt exhaustion, with three attempts per connection and 24-hour message lifetime; relay attempts remain capped. The two-device evidence confirms recovery for previously stuck messages, but longer routes, adversarial flooding and background reliability remain untested on devices. Release should wait for the high findings and focused regression tests to be addressed.
