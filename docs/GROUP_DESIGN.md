# Private group design (0.6.0-alpha, D46)

## Identity and ownership

A group has a random 16-byte ID, distinct from any contact identity. Its creator is the only owner. Only the owner changes the name or membership, so there are no conflicting administrators. Ownership cannot be transferred. The owner cannot leave without closing the group.

Limits: 8 members including the owner (`Capacity.GROUP_MEMBERS`, the wire parser accepts up to 16), 32 groups per phone, 500 stored group messages, 1024 UTF-8 bytes per message, 32 bytes per member name in the roster.

## Encryption and authentication

There is no shared group key. Each group item is sent as a separate envelope to each recipient, using the existing per-recipient HPKE encryption and Ed25519 signature. Relays see ordinary opaque envelopes with the same kind and format as private texts. The group ID, roster revision, message ID and text are inside the encrypted and signed body, so a relay cannot read them and nobody can move a message to another group or sender.

There is no forward secrecy. Recipient keys are static.

## Wire content

A structured body sets plaintext flag `0x40`. After the sender descriptor and optional profile it holds one of:

| Type | Fields |
|---|---|
| 1 message | group 16, roster revision u32, message ID 16, created u64, UTF-8 text |
| 2 roster | group 16, revision u32, closed u8, name (u8 length), member count u8, then per member: encryption key 32, signing key 32, joined u8, name (u8 length) |
| 3 answer | group 16, revision u32, join u8 (1 accept, 0 decline or leave) |

The owner of a roster is its envelope's authenticated sender.

## Acceptance rules

A transfer that fails these rules is rejected, so the sender retries within the normal limits.

- **Roster for an unknown group:** the sender must be a saved contact and the owner entry. An invitation from anyone else is refused. The new group is *invited* until the user accepts.
- **Roster for a known group:** the sender must be the stored owner. A revision not higher than the stored one is acknowledged and ignored, which covers replays and out-of-order delivery.
- **Message:** this phone must have joined, and the sender must be in this phone's current roster.
- **Answer:** this phone must own the group and the sender must be a member or former member.

## Membership and consistency

States on one phone: invited, joined, left, removed. The owner publishes a new revision after every change: invite, accept, decline, leave, add, remove, rename, close. Removed members are sent the new roster so they learn it. A re-added member must accept again: the owner ignores an answer written before the revision at which that member was added again. A member who accepted and never learned of a removal sends the acceptance again.

Disconnected phones converge only when messages reach them:

- A member whose roster is old may keep sending to someone already removed, until the new roster arrives. The removed member refuses those messages once they know; others accept from a member only while their own roster lists them.
- A newly joined member is not sent messages by someone who has not yet seen them join.
- When the owner receives a message carrying an old revision, the current roster is sent to that member again.
- Roster and answer envelopes expire after 24 hours like any message. The owner can send the membership again, and a member can send their answer again.
- On learning of a removal, a phone cancels its own queued group envelopes to that person. Copies already delivered cannot be erased.

Removal is therefore not instant across the group, and the app does not claim it is.

## Delivery state

One logical message on screen, with one envelope per joined recipient. Each recipient's authenticated receipt is tracked on its own: "Delivered to 2 of 4". It shows delivered to all only when every recipient's receipt is verified. State survives restart.

## Privacy

Members learn each other's public keys and advertised names from the roster. The owner's private aliases are not shared. Members are not added to anyone's contacts. A member who is not a contact cannot open a private conversation except through the usual message request. Blocking a member refuses everything from them, including their group messages, and stops this phone sending to them.

## Cost

A message to an 8-member group uses 7 of the 256 queue slots and about 35 seconds of pacing on a single link (one new envelope per 5 seconds). Forming an 8-member group takes up to about 56 control envelopes from the owner. Queue capacity is checked before any copy is stored, so a message is queued for everyone or for no one.
