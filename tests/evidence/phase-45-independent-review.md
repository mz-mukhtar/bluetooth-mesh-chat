# Phase 4–5 independent source review

- Date: 2027-01-01. Read-only reviewer agent `/root/review_phase45`, separate from the implementer.
- Scope: committed source diff `a1c9471..1c0b9d2`; lifecycle, SQLite, pins, delivery, UI and privacy. No ADB or phone work. Review was source-only.
- Resolution: implementer correction checkpoint follows `1c0b9d2`. All six findings below were addressed in source and covered by the full host build; physical behavior remains unverified.

| Severity | Source and impact | Resolution |
|---|---|---|
| High | `MeshSession.show` and `MeshStorage.load` overlaid an expired replay tombstone onto archived content, temporarily hiding a conversation. | Prefer archived envelope after tombstoning; verify expiry and database reopen in `SqlJournalTest` and outgoing status in `ConversationStateTest`. |
| High | `MessengerScreen` required a running mesh to edit local contacts, name or history, blocking offline management when radio permission was denied. | Use `MeshStorage` offline commands serialized with the service writer and protected SQLite. Keep sending gated. |
| High | `MeshSession.remove` swallowed an unexpected SQLite transaction failure after its in-memory pin changed. | Catch only validation rejection; unexpected storage failure ends the secure actor and service. |
| Medium | Main UI called the insecure direct lab a secure mesh session. | Show an explicit insecure lab state, Stop and Diagnostics controls. |
| Medium | QR candidate vanished before a durable pin succeeded and rejection had no UI feedback. | Publish the successful pin first; retain candidate and show an error on rejection. |
| Medium | Stop could leave a retained message labeled Sending indefinitely. | Store the resting journal status with each view item and restore it at Stop. |

The reviewer did not edit files. No physical, visual or accessibility acceptance is inferred from this source review.
