# Local public channels (0.6.0-alpha, D47)

Public content is **signed, not confidential**. Any participating phone that receives it can read it. It is never a private or group message, uses its own frame types and signature context, and nothing turns a private conversation into a public one.

## Channel types

- **Announcements:** only the owner and up to 4 publishers listed in the descriptor may post.
- **Discussion:** anyone who has the channel may post, subject to rate limits.

A channel is joined only by scanning or pasting its code. There is no discovery broadcast, and a phone never sends a list of the channels it joined. Offering an item does reveal the channel ID of that item to the directly connected phone.

## Wire items

Names are at most 128 UTF-8 bytes, the same limit as identity cards, and descriptions at most 256.

Channel ID = first 16 bytes of SHA-256(owner descriptor, 16-byte nonce), so a descriptor cannot claim someone else's channel. An item ID is the first 16 bytes of SHA-256 of its bytes.

| Item | Fields, all signed by the named identity under `OfflineMesh/Public/v1` |
|---|---|
| 1 descriptor | type, owner descriptor 69, nonce 16, announcement u8, revision u32, name (u8), description (u16), publisher count u8, publisher IDs 32 each; signed by the owner |
| 2 post | type, channel ID 16, author descriptor 69, created u64, lifetime u32 ms, author name (u8), text (u16); signed by the author |

Mesh frames: 8 offer (item ID 16, channel ID 16), 9 request (item ID 16), 10 item (links traversed u8, item bytes, at most 1400). The link counter is unsigned and untrusted.

## Forwarding and limits

"Local" means the reachable participating mesh. There is no geographic boundary, and a post may travel beyond where it was written.

- An item is fetched only for a joined channel, or by a relay whose owner turned on **Carry public channels**, which is off by default.
- With **relaying off** (D49) a phone offers only its own posts and channel descriptors. It still receives what others offer for channels it joined. With relaying on it also passes on other people's items in joined channels.
- At most 4 links, lifetime at most 24 hours (posts default to 12).
- Private traffic is scheduled first: a link gets a public offer only when it has no private exchange in flight, at most one every 5 seconds.
- An offer that drew no request is repeated on the same connection after 60 seconds, so a phone that joins a channel (or turns carrying on) while connected still receives it. An item that was sent is not offered again on that connection.
- Receive limits: 6 posts per author per minute, 30 items per minute in total, 12 offers per link with one more each second. Only validly signed, wanted items count toward the total. An item that was sent may be offered again after 5 minutes, so one dropped by a limit can still arrive.
- 16 joined channels, 64 posts shown per channel, 64 carried items for others. Carried items are deleted when they expire. Posts in joined channels stay as local history but are no longer forwarded after expiry. The publisher list in force stays on offer. When a channel is full, posts from identities that are neither the owner, a contact, a group member nor this phone are dropped first.
- Text at most 1024 UTF-8 bytes.

## Moderation

Users can block an author, leave a channel, and choose whether a channel notifies (off by default). An owner can change publishers; the new descriptor spreads like a post, so phones that have not received it keep the old list. Copies already delivered cannot be deleted. There is no global moderation.

Rate limits are per phone and reset when the app process or mesh session restarts. A hostile sender can create new identities, so the global limits are the bound that holds.

## Privacy

Posting reveals your identity key and card name to everyone who receives the post, and links posts to your identity card.
