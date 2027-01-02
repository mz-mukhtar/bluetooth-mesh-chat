# Independent review of 0.6.0-alpha

- Date: 2027-01-02. Reviewed commit: `852c212`.
- Reviewers: two separate Claude agents that had not written the code, read-only, static reading only. One took protocol, security and storage; one took the Android runtime and UI. This is not a human or third-party audit.
- Corrections by the implementer, on `verify-0.6`. The corrections themselves have **not** been independently re-reviewed.
- Status meanings: FIXED has a code change; a regression test where "test" is noted. PARTIAL reduces the problem. OPEN is unchanged.

## Protocol, security and storage

| Severity | Finding | Status |
|---|---|---|
| High | Nearly expired junk relay envelopes filled the 4,096-record ledger for a day, blocking all traffic | FIXED, test |
| High | A group member's text without an introduction, with request slots full, threw and stopped the mesh on every restart | FIXED, test |
| High | A false acceptance under the recipient's ID ended direct delivery, or lost a receipt, permanently | FIXED, test (D51, D52) |
| Medium | Public items dropped by a rate limit were never offered again; junk used the shared allowance | FIXED, test |
| Medium | A neighbor can fill the 256 relay slots; carried junk delayed this phone's own messages | PARTIAL: own envelopes go first. No per-neighbor cap |
| Medium | A channel's publisher list stopped spreading after 24 hours | FIXED, test |
| Medium | New identities could push a discussion channel's whole history out | PARTIAL: strangers' posts are dropped first. Seen IDs are still not persisted |
| Medium | A group answer written before removal could rejoin a member | FIXED, test |
| Low | Network reports are linkable to identity by a direct neighbor | PARTIAL: consent text corrected; design unchanged |
| Low | Edits made with the mesh stopped reset the clock rollback mark | FIXED, test |
| Low | Group ID is not bound to its owner; a member could race to claim it | OPEN (needs a wire change) |
| Low | A declined invitation can reappear before the owner processes the decline | OPEN |
| Low | A neighbor can probe whether you joined a channel whose ID it knows | OPEN |

## Android runtime and UI

| Severity | Finding | Status |
|---|---|---|
| High | A reused group message ID crashed the group screen on every opening | FIXED, test of the key; screen not exercised |
| Medium | Mesh tab could crash when started before the identity loaded | FIXED |
| Medium | Mesh tab's Start ignored the Relay setting | FIXED |
| Medium | Notifications outlived block, ignore, clear, leave and delete | FIXED |
| Medium | Muted unread entries inflated generic alerts | FIXED, test |
| Medium | Channel screen did not follow new posts | FIXED |
| Medium | Report consent text understated what is shared | FIXED |
| Medium | A stranger's chosen name looked like a contact's in notifications | FIXED, test |
| Low | Stopped view showed group copies as sending | FIXED, test |
| Low | Drafts and scroll position lost on navigation | FIXED |
| Low | Double tap could create two groups or channels | FIXED for create and join. Rotating during a send can still send twice |
| Low | Permanently denied permission left a dead button | FIXED |
| Low | A busy actor stopped the mesh on a user action | FIXED |
| Low | Switches and checkboxes unlabelled for screen readers | FIXED |
| Low | A tap on a post offered to block its author | FIXED (long press) |
| Low | Every arrival alerted again | FIXED (once per 20 s per conversation) |

## Found by the implementer during this verification

| Severity | Defect | Status |
|---|---|---|
| High | A phone stopped receiving after 256 messages in a day; a relay stopped after about 128 | FIXED, test (D50) |
| High | Relayed receipts kept queue slots, stopping reception after 256 relayed messages | FIXED, test (D52) |
| High | Introduced by the D51 fix and caught by simulation: resends crowded out receipts (134 of 330 delivered) | FIXED, test (D52) |
| Medium | A second copy of a used receipt was rejected, so its carrier resent it until expiry | FIXED, test |
| Medium | Relay off still forwarded public posts and network reports | FIXED, test (D49) |

Recommendation: the High findings are fixed and covered by tests. The corrections need a second independent review before wider distribution.
