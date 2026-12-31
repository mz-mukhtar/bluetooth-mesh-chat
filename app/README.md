# Bluetooth Mesh Lab

Phase 1 debug APK for direct BLE fixture tests. The Compose screen shows
permissions, scanner and advertiser availability, ready peers, GATT role/MTU,
and a redacted in-memory event list. The foreground notification provides a
Stop action. The app uses fixed ASCII, Unicode, and 1 KiB synthetic fixtures.
A locked test can be armed for natural sleep or with a time-limited wake lock.

Build and install instructions are in [local setup](../docs/LOCAL_SETUP.md).
Use the [Phase 1 phone procedure](../docs/FIELD_TEST_GUIDE.md#phase-1-phone-procedure)
to collect test evidence and check the [gate record](../docs/PROGRESS.md).
