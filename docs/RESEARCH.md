# Phase 0 research — evidence and engineering implications

Reviewed 2026-12-31. The sources are primary project documentation, official specifications, or platform references. This is a targeted desk review, not an exhaustive literature review or live-device experiment. Dynamic docs can change; recheck compatible versions/API behavior before implementation. Findings below paraphrase sources; no third-party source code has been imported.

## 1. Which networking architecture?

| Approach | Fit for phone-first offline chat | Conclusion |
|---|---|---|
| BLE GATT + custom app-level mesh | Discovery and data links using phone APIs; app controls routing, queues, and endpoint encryption. Needs real testing of concurrent roles/background. | Baseline; D06. |
| Bluetooth SIG Mesh | A standardized provisioned mesh with defined node/proxy roles and networking/security model. Typical phone access can use a proxy node rather than automatically serving as a full relay. | Do not assume Android provides a ready mesh relay stack; not our interoperability target. [S01] |
| Bluetooth Classic | Possible direct sockets but a different pairing/discovery model; must still implement relay scheduling. | Not initial transport; assess only if BLE feasibility fails. |
| Wi-Fi Aware | Direct local discovery and connectivity without access point; availability varies with hardware/resource state on API 26+. | Optional higher-throughput transport later. [S02] |
| ESP32 Wi-Fi AP | Can serve a local web app but requires hardware coverage and is not the desired phone-only topology. | Earlier hardware concept not discarded; not our initial runtime. |
| ESP32 BLE GATT | ESP-IDF supports BLE host stacks and GATT examples; a NimBLE-based bridge/relay is plausible. | Phase 8 only. Investigate real board support, memory, roles, interoperability. [S03] |
| LoRa/Meshtastic | Dedicated LoRa hardware and a different radio protocol; managed flooding and delivery/routing behavior provide lessons. | Reference, not dependency or compatible protocol. [S04] |

## 2. Android feasibility and constraints

- Official Android BLE background guidance supports keeping Bluetooth connections via a user-visible foreground service of type connectedDevice for relevant connected-device work, subject to foreground-start restrictions. A terminated process loses its GATT connection. Starting from the visible UI is a much safer design than silently starting later. A PendingIntent scan or companion association may help some use cases, but companion association has constraints with filtering and rotating addresses; a changing mesh of strangers is not obviously a fit. [S05, S06]
- The scanner API identifies a critical screen-off behavior: unfiltered scanning is suspended when the display turns off. Register a service-UUID filter and validate screen-off discovery on real phones. This is necessary, not sufficient across OEMs. [S07]
- Android 12+ nearby-device runtime permissions cover scanning, connection and advertising separately. If the app truly never derives location, evaluate using neverForLocation; it can exclude some advertisements, so verify our service UUID reachability. Android 11 and below need additional location handling in applicable cases; start with API 31+ if owner phones allow. [S08]
- Android 13+ user Task Manager can stop an app with an active foreground service, removing it from memory. Respect user intent; do not attempt hidden resurrection. [S09]
- Foreground service types and associated permissions have target-level and distribution requirements. For BLE-connected operation, assess connectedDevice plus the Bluetooth runtime prerequisite. Check the current documentation and any remoteMessaging distinction before final manifest; do not request types as workarounds. [S06]
- GATT operations are asynchronous (service discovery, subscription, characteristic writes). Use serialized per-link operation queues and callbacks. Android 14 changes requesting behavior for ATT MTU; actual payload size still depends on negotiated result and operation overhead; no hard-coded 517 or large packet assumption. [S10, S11]
- The project cannot prove radio reliability in an emulator. Check whether each physical phone has a BLE advertiser, supports connectable advertising/GATT-server operation, and simultaneous scan/advertise plus client/server roles. Capability flags are not sufficient proof of concurrency. Log results and cap active links initially. [S12]
- Background execution, reboot before first unlock, OEM battery modes and poor signal need distinct tests. Foreground service is not an immunity guarantee. Use system tracing/power profiling and Batterystats, with carefully matched idle-vs-mesh windows. Battery Historian is not actively maintained according to Android docs. [S13]

**Decision:** prioritize filtered scanning and two-phone locked-screen smoke in Phase 1. If we cannot discover a new neighbor while a supported phone is locked, investigate promptly and record which model/API/power condition failed before adding routing. Background reliable relaying is a feasibility gate, not a cosmetic feature.

## 3. Comparable systems

| Reference | Verified approach from published documentation | Lesson, not a copied implementation |
|---|---|---|
| Bitchat Android | Published implementation describes BLE multi-hop, bounded hops, foreground mesh service, Kotlin/Compose, retries, Noise private messaging and additional online/Wi-Fi transports. [S14] | Android phone mesh is a credible prototype direction. Study component separation and real-device validation; no internet/Nostr/Tor/location features in our scope. README claims are not independent performance/security proof. |
| Meshtastic | Documentation describes hop-bounded managed flooding, suppression and separate endpoint acknowledgments over LoRa. [S04] | Deduplication, suppression, short bounded dissemination and distinguish link success from endpoint receipt. Radio assumptions do not transfer to BLE. |
| Briar | Documentation describes direct peer synchronization over local Bluetooth/Wi-Fi, encrypted communication, mailbox/delayed connectivity. [S15] | Local identities and contact-based trust; do not assume arbitrary participant relaying of private direct messages from this reference. |
| Delay-tolerant networking (BPv7) | Standard specifies persistent bundles with lifetime, hop count and age. [S16] | Model intermittent encounters and expiry explicitly. We are not implementing BPv7 or claiming compatibility. |

The relevant engineering question is not whether another app already exists, but how the proposed protocol behaves in real local conditions and how we measure reliability, latency, overhead and battery in a phone-dense campus setting. Do not claim novelty without a literature and baseline comparison.

## 4. Routing choices

- Direct-only: low overhead, but no multi-hop; retain as experimental baseline and preferred next hop when destination is current neighbor.
- Naive flooding: easy to demonstrate but cyclic traffic, duplicate transfer and unbounded memory can overwhelm the mesh. Reject.
- Controlled flooding with exact deduplication, finite hops and lifetime, per-neighbor transfer ledger and bounded encounter inventory: simple enough to validate and handles disconnected paths over time. Choose for MVP.
- AODV-like discovery or link-state: paths can quickly go stale with mobile intermittent participants; discovery/updates introduce more overhead. Defer until evidence supports a change.
- Spray-and-wait or encounter-aware selection: good future comparison, but careful replica budgeting and privacy choices are required. Phase 6/7 simulator comparisons after controlled flooding works.

A mesh path need not be simultaneously present along the entire route if a relay stores an envelope and physically meets the next neighbor later. Conversely, if there is no such contact path before expiry, delivery is impossible. Hop count is measured in link traversals, not hypothetical geographic range. No assumed distance from RSSI.

## 5. Security alternatives

- BLE pairing/link encryption is useful for local links but cannot protect content from application-level relays across multiple links. Treat all relays and transport inputs as untrusted.
- Noise offers authenticated interactive session patterns, but a peer that is unreachable cannot always participate in immediate handshakes; using an interactive stream alone is insufficient for our asynchronous courier requirement. [S17]
- Signal's asynchronous prekey and ratchet protocols provide sophisticated key establishment and forward-secrecy mechanisms but introduce prekey distribution, session ordering/persistence and recovery requirements. Avoid reimplementing them or pretending server-distribution assumptions disappear. [S18, S19]
- HPKE (RFC 9180) provides structured public-key envelope encryption; recipient can decrypt later with its key. The Tink Java hybrid encryption and signature APIs are a candidate maintained library, explicitly distinguishing confidentiality from sender authentication. Use both via supported primitives and bind immutable routing metadata to authenticated content. Static-recipient-key envelopes have no full historical forward secrecy; document tradeoff. [S20–S23]
- Android Keystore can protect key material against extraction, and usage restrictions differ by key implementation/device. For supported library keysets, wrap at rest with a non-exportable Android Keystore key; do not claim library X25519 private material itself resides in secure hardware without evidence. Protect backups/exports and test lock behavior. [S24]

**Decision:** provisional per-message public-key encryption plus sender signatures with QR-pinned public keys, because independent delayed messages and receipts are easier to reason about. P3 must validate Android/library compatibility, key serialization, context binding, replay, negative tests and review. Prototype phase 1–2 uses fixed synthetic lab fixtures, not insecure user messaging. Adopt a ratchet/prekey design only via an approved ADR and evidence.

## 6. Reference index

All links are official references or original project sites, consulted 2026-12-31.

| ID | Source |
|---|---|
| S01 | Bluetooth SIG, [Bluetooth Mesh Networking Primer](https://www.bluetooth.com/bluetooth-mesh-networking-primer/) (proxy roles and mesh architecture). |
| S02 | Android Developers, [Wi-Fi Aware overview](https://developer.android.com/develop/connectivity/wifi/wifi-aware). |
| S03 | Espressif, [ESP-IDF Bluetooth API](https://docs.espressif.com/projects/esp-idf/en/stable/esp32/api-reference/bluetooth/index.html). |
| S04 | Meshtastic, [mesh broadcast algorithm](https://meshtastic.org/docs/overview/mesh-algo/) and [hop scaling](https://meshtastic.org/docs/development/reference/hop-scaling-internals/). |
| S05 | Android Developers, [communicate in the background with BLE](https://developer.android.com/develop/connectivity/bluetooth/ble/background). |
| S06 | Android Developers, [foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types). |
| S07 | Android Developers, [BluetoothLeScanner API](https://developer.android.com/reference/android/bluetooth/le/BluetoothLeScanner). |
| S08 | Android Developers, [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions). |
| S09 | Android Developers, [handle user-initiated stopping](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping). |
| S10 | Android Developers, [transfer BLE data](https://developer.android.com/develop/connectivity/bluetooth/ble/transfer-ble-data). |
| S11 | Android Developers, [BluetoothGatt API, requestMtu](https://developer.android.com/reference/android/bluetooth/BluetoothGatt). |
| S12 | Bitchat Android, [README/build/test notes](https://github.com/permissionlesstech/bitchat-android); verify platform capabilities directly with Android APIs and physical devices. |
| S13 | Android Developers, [battery measurement](https://developer.android.com/topic/performance/power/setup-battery-historian). |
| S14 | Bitchat Android, [project repository](https://github.com/permissionlesstech/bitchat-android) (features and components, not independent validation). |
| S15 | Briar, [how it works](https://www.briarproject.org/how-it-works/) and [user manual](https://briarproject.org/manual/). |
| S16 | IETF, [RFC 9171 — Bundle Protocol v7](https://www.rfc-editor.org/rfc/rfc9171.html). |
| S17 | [Noise Protocol Framework](https://noiseprotocol.org/noise.html). |
| S18 | Signal, [X3DH key agreement](https://signal.org/docs/specifications/x3dh/) (server/prekey distribution assumptions). |
| S19 | Signal, [Double Ratchet](https://signal.org/docs/specifications/doubleratchet/). |
| S20 | IETF, [RFC 9180 — HPKE](https://www.rfc-editor.org/rfc/rfc9180.html). |
| S21 | Google Tink, [hybrid encryption](https://developers.google.com/tink/hybrid). |
| S22 | Google Tink, [supported key types](https://developers.google.com/tink/supported-key-types). |
| S23 | Google Tink, [digital signatures](https://developers.google.com/tink/digitally-sign-data). |
| S24 | Android Developers, [Android Keystore](https://developer.android.com/privacy-and-security/keystore). |
| S25 | Android Developers, [AGP/Studio compatibility](https://developer.android.com/build/releases/about-agp) and [AGP 9.4 compatibility example](https://developer.android.com/build/releases/agp-9-4-0-release-notes). |

## 7. Unresolved empirical questions

Support for simultaneous client/server radio roles across the owner's three phones; service startup behavior on their Android builds; sustainable peer count and scan duty cycle; actual MTU; indoor/outdoor link availability; background discovery and lock behavior; performance when many participants share the collision domain; dependency and key management API compatibility. None can be certified from literature alone. See risk register and tests.

## Phase 1 Android API verification

- The adapter uses service-UUID-filtered scanning for the screen-off lab,
  Nearby-device runtime grants and `neverForLocation`. Device filtering and
  background behavior need T01/T03/T07 evidence. [Android scanner reference](https://developer.android.com/reference/android/bluetooth/le/BluetoothLeScanner), [Android Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions).
- The foreground service declares `connectedDevice` and its specific
  permission. The lab requires notifications to be enabled and provides Stop in
  the notification and app. [Android foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types), [Android BLE background guide](https://developer.android.com/develop/connectivity/bluetooth/ble/background).
- The client starts writes with response and the server sends confirmed
  indications. Both wait for callbacks between chunks. MTU starts at 23 and
  uses the callback result after a successful exchange, including on OS versions
  that request 517 when the first client negotiates. [Android GATT client reference](https://developer.android.com/reference/android/bluetooth/BluetoothGatt),
  [Android GATT server reference](https://developer.android.com/reference/android/bluetooth/BluetoothGattServer).
