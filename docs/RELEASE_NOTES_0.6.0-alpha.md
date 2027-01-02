# Mesh Chat v0.6.0-alpha — experimental build, not published

For consenting friends to try with non-sensitive messages on Android 12 or newer. Debug-signed and debuggable. Security review and physical acceptance are incomplete; not for emergencies or private conversations.

## Changes since 0.5.0-alpha

- **Contacts:** up to 256, identified by key, with signed display names, local aliases and blocking. Existing contacts and history are migrated.
- **Notifications:** local alerts for new messages, without names or text unless you turn previews on. Unread counts persist.
- **Mesh view:** observed, reported and stale links, and per-message route records. Sharing network reports is optional and off by default.
- **Private groups:** up to 8 people, encrypted separately for each member, with per-person delivery state.
- **Public channels:** announcements or open discussion, joined by code. Anyone taking part can read them. Carrying channels you have not joined is off by default.
- **Fixes:** phones and relays no longer stop after a few hundred messages in a day; a busy link no longer stalls; messages to removed or blocked contacts no longer claim to be waiting; a crafted message can no longer stop the mesh or crash a group screen; relay off now forwards nothing written by others.

## Before installing

- **0.6 and 0.5 phones cannot connect to each other.** Update every test phone together.
- Install over the existing app with the same signing key. Do not uninstall or clear data: that destroys the identity and history. There is no downgrade path.
- With relaying off your phone forwards nothing written by others, so public posts then reach only phones linked directly to their author. Posting reveals your identity key and card name.

## Current limits

- No Internet or location permission, account, server or SIM. Camera only for QR scanning.
- No forward secrecy. Nearby participants can observe link and routing metadata.
- One phone has installed it over 0.5.0 and passed screen, service and persistence checks. Linking, delivery, groups, channels between phones and relay have host tests only.
- Delivery, range, background operation and battery use are not guaranteed.
- No source license has been selected.
