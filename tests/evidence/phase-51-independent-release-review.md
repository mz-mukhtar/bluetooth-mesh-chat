# Independent release source review — 2027-01-01

- Reviewer: separate read-only agent reviewing committed `1a8cbc2` against `cc8e7d1` after reading the governing security/protocol material and latest physical evidence.
- Scope: unknown-sender admission, custom secure text, receipts, retry and resource bounds, privacy and UI semantics.
- Review did not operate devices, edit code or establish physical/security acceptance.

| Severity | Source at reviewed commit | Reproduction and impact | Correction in follow-up working tree |
|---|---|---|---|
| High | `MessengerScreen.kt:315`, also 192 and 265 | Two distinct attacker-chosen message IDs can have the same Java array hash. Both pass protocol replay checks, but duplicate Compose `LazyColumn` keys may crash chat rendering. | Use a full-ID stable key for messages, unsaved senders and observed links. Add a constructed hash-collision regression test. |
| High | `Router.kt:242–243` | Reject three unknown-sender texts without closing the BLE session, then verify the sender. The old per-session cap prevents any further attempt on that link until reconnect or expiry. | Permit paced direct retry on the stable link, with a durable 32-attempt and original-expiry cap; after eight attempts, pace no faster than hourly. Keep relay limits. Add stable-session and restart tests. |
| Medium | `Router.kt:226–227` | Ignore an unsaved sender after recipient inbox persistence but before the already sealed receipt is sent. The descriptor disappears and `answerable()` blocks the receipt, leaving the sender without Delivered. | Permit a sealed, stored receipt to continue to its original destination. Add a regression test. |
| Medium | `MeshSession.kt:199–201`, 314 | A burst of incoming frames can fill the 64-task actor channel; `submit` then invokes a fatal stop before router rate limiting. | Drop new incoming frames on channel pressure and emit at most one local, content-free note per minute; retain fatal behavior for local control command overflow. Physical hostile-traffic stress remains pending. |
| Documented availability risk | `MeshSession.kt:304–310`, `Router.kt:262–269` | HELLO routing IDs are not authenticated. A hostile link can occupy a claimed recipient ID, delaying a genuine connection. It cannot decrypt text or produce a valid endpoint receipt. | Remains a protocol limitation requiring a reviewed identity handshake change; UI labels the link unverified. No production claim. |

The reviewer found no plaintext fallback, silent trust of unknown senders or path to mark Delivered using a forged receipt in the reviewed source. Corrections passed the full [118-test host build and lint recheck](phase-51-host.md). The debug alpha remains limited to consenting, non-sensitive testing; owner and physical security gates remain pending.
