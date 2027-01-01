# Mesh Chat v0.5.0-alpha — experimental prerelease

This build is for consenting friends to try with non-sensitive messages on Android 12 or newer. It is debug-signed and debuggable. Security review and physical acceptance remain incomplete; it is not suitable for emergencies or private conversations.

## Changes

- Write arbitrary, validated secure text up to 1024 UTF-8 bytes, including multiline and Unicode. The draft clears only after encrypted, durable local acceptance.
- Review limited encrypted requests from previously unknown senders without automatically trusting their keys. Verified contacts still require in-person QR/fingerprint confirmation.
- Use Chats, Contacts, Mesh, Settings, About and separate Diagnostics in the navy/cyan Android interface. The Mesh view shows local observed links, not a map of the wider network.
- Restore retries for held messages after a recipient verifies a sender; bound and pace direct attempts even when the BLE link stays connected. Keep previously sealed receipts eligible after Ignore.
- Correct transactional request admission, ignored-history cleanup, bounded control responses and collision-free message list keys.

## Install and use

Download the APK and SHA256SUMS.txt from this prerelease. Check the checksum, then install the APK on each consenting Android 12+ device. A future update must use the same test signing certificate to preserve app data. In Contacts, show your public QR or scan a friend's QR and compare the complete fingerprint in person before saving. Start mesh explicitly. Direct communication is preferred; participating relays may store and forward encrypted envelopes when a direct recipient link is unavailable. Turn relaying off in Settings if you do not wish to participate.

## Current limits

- No Internet or location permission, account, server or SIM requirement. Camera is requested only for QR scanning.
- No forward secrecy with the current static recipient keys. Nearby participants can observe link and routing metadata. Unknown senders with a recipient's public QR can submit bounded requests; Ignore does not block future attempts.
- Delivery, multi-hop paths, screen-off reception, battery impact and cross-device compatibility are not guaranteed. The three-device, locked-screen and broader physical security acceptance runs remain pending.
- The project has not selected a source license. Public repository visibility does not grant reuse rights.
