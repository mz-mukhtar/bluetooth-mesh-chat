package org.offlinemesh.chat.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import org.offlinemesh.core.FixtureLedger
import org.offlinemesh.core.LabFixture
import org.offlinemesh.core.LabLink
import org.offlinemesh.core.LinkRole
import org.offlinemesh.core.PeerAddressBook
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.ServerAdmission
import org.offlinemesh.core.Transport
import org.offlinemesh.core.TransportEvent
import org.offlinemesh.core.ValueSize
import org.offlinemesh.core.replacesExisting
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

private val SERVICE = UUID.fromString("95143e76-185e-4f61-8788-29cabbdf329a")
private val RX = UUID.fromString("95143e77-185e-4f61-8788-29cabbdf329a")
private val TX = UUID.fromString("95143e78-185e-4f61-8788-29cabbdf329a")
private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
private const val MAX_LINKS = 4
private const val MAX_CALLBACKS = 64
private const val OPERATION_MS = 12_000L
private const val WRITE_MS = 5_000L

/** Single-use adapter. The service checks Bluetooth permissions before starting and during operation. */
@SuppressLint("MissingPermission")
internal class BleTransport(
    private val context: Context,
    private val session: UUID,
    private val event: (TransportEvent) -> Unit,
    private val fatal: (String) -> Unit,
    private val profile: org.offlinemesh.core.Profile = org.offlinemesh.core.Profile.FIXTURE,
    private val onMesh: (PeerHandle, ByteArray) -> Unit = { _, _ -> },
) : Transport {
    private enum class Phase { CONNECTING, MTU, DISCOVERY, SUBSCRIBE, HELLO, READY }

    private class Link(val device: BluetoothDevice, val handle: PeerHandle, val role: LinkRole) {
        var phase = Phase.CONNECTING
        var deadline = 0L
        var writeDeadline = 0L
        var mtu = ValueSize.DEFAULT_MTU
        var client: BluetoothGatt? = null
        var rx: BluetoothGattCharacteristic? = null
        var wire: LabLink? = null
        var rssi: Int? = null
    }

    private data class Backoff(val failures: Int, val until: Long)

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val radio: BluetoothAdapter? get() = manager?.adapter
    private val handler = Handler(Looper.getMainLooper())
    private val ledger = FixtureLedger()
    private val queuedCallbacks = AtomicInteger()
    private val callbackOverflow = AtomicBoolean()
    private val links = linkedMapOf<PeerHandle, Link>()
    private val incoming = mutableMapOf<BluetoothDevice, Link>()
    private val admission = ServerAdmission<BluetoothDevice>(MAX_LINKS)
    private val addresses = PeerAddressBook(::now)

    /** Clients of dropped links whose physical connection another link still uses. */
    private val parked = mutableListOf<Pair<BluetoothDevice, BluetoothGatt>>()
    private val backoffs = LinkedHashMap<BluetoothDevice, Backoff>()
    private lateinit var serviceTx: BluetoothGattCharacteristic
    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var server: BluetoothGattServer? = null
    private var indicating: Link? = null
    private var nextHandle = 0
    @Volatile private var active = false
    private var advertising = false
    private var startupDeadline = 0L
    private var nextConnect = 0L

    private fun now() = SystemClock.elapsedRealtime()

    private val watchdog = object : Runnable {
        override fun run() {
            if (!active) return
            guard {
                val time = now()
                when {
                    radio?.isEnabled != true -> fatal("Bluetooth turned off")
                    !advertising && time >= startupDeadline -> fatal("BLE startup timed out")
                    else -> {
                        for (link in links.values.toList()) {
                            if ((link.phase != Phase.READY && time >= link.deadline) ||
                                (link.writeDeadline != 0L && time >= link.writeDeadline) ||
                                link.wire?.expired() == true
                            ) drop(link, "Timed out in ${link.phase.name.lowercase()}")
                        }
                    }
                }
            }
            if (active) handler.postDelayed(this, 1_000)
        }
    }

    override fun start() {
        check(!active)
        active = true
        startupDeadline = now() + OPERATION_MS
        guard {
            val adapter = radio
            if (adapter?.isEnabled != true) {
                fatal("Bluetooth is unavailable or turned off")
                return@guard
            }
            scanner = adapter.bluetoothLeScanner
            advertiser = adapter.bluetoothLeAdvertiser
            if (scanner == null || advertiser == null) {
                fatal("This device cannot scan and advertise in the lab")
                return@guard
            }
            serviceTx = BluetoothGattCharacteristic(TX, BluetoothGattCharacteristic.PROPERTY_INDICATE, 0)
            serviceTx.addDescriptor(BluetoothGattDescriptor(
                CCCD, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ))
            val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            service.addCharacteristic(serviceTx)
            service.addCharacteristic(BluetoothGattCharacteristic(
                RX, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE,
            ))
            server = manager?.openGattServer(context, serverCallbacks)
            if (server?.addService(service) != true) {
                fatal("Could not register the GATT server")
                return@guard
            }
            handler.postDelayed(watchdog, 1_000)
        }
    }

    override fun stop() {
        active = false
        advertising = false
        handler.removeCallbacksAndMessages(null)
        runCatching { scanner?.stopScan(scanCallbacks) }
        runCatching { advertiser?.stopAdvertising(advertiseCallbacks) }
        links.values.toList().forEach { drop(it, null) }
        parked.map { it.first }.distinct().forEach(::releaseParked)
        runCatching { server?.close() }
        scanner = null
        advertiser = null
        server = null
        indicating = null
        backoffs.clear()
        admission.clear()
        addresses.clear()
    }

    fun closeMeshPeer(peer: PeerHandle) {
        guard { links[peer]?.let { drop(it, "Invalid mesh greeting or frame") } }
    }

    fun sendMesh(peer: PeerHandle, data: ByteArray): Boolean {
        val link = links[peer]?.takeIf { it.phase == Phase.READY } ?: return false
        if (link.wire?.queueMesh(data) != true) return false
        guard { pump(link) }
        return true
    }

    override fun send(peer: PeerHandle, fixture: LabFixture): Boolean {
        val link = links[peer]?.takeIf { it.phase == Phase.READY } ?: return false
        if (link.wire?.queue(fixture) != true) return false
        guard { pump(link) }
        return true
    }

    private fun guard(work: () -> Unit) {
        if (!active) return
        try {
            work()
        } catch (_: SecurityException) {
            fatal("Nearby device permission is unavailable")
        } catch (_: IllegalStateException) {
            fatal("Bluetooth is no longer available")
        }
    }

    private fun dispatch(work: () -> Unit) {
        if (Looper.myLooper() == handler.looper) {
            guard(work)
            return
        }
        if (!active) return
        if (queuedCallbacks.incrementAndGet() > MAX_CALLBACKS) {
            queuedCallbacks.decrementAndGet()
            if (callbackOverflow.compareAndSet(false, true)) {
                handler.post { guard { fatal("Bluetooth callback capacity exceeded") } }
            }
            return
        }
        handler.post {
            queuedCallbacks.decrementAndGet()
            guard(work)
        }
    }

    private fun advance(link: Link, phase: Phase) {
        link.phase = phase
        link.deadline = now() + OPERATION_MS
    }

    private fun newLink(device: BluetoothDevice, role: LinkRole, phase: Phase): Link =
        Link(device, PeerHandle(++nextHandle), role).also {
            links[it.handle] = it
            advance(it, phase)
        }

    private fun drop(link: Link, reason: String?) {
        if (links.remove(link.handle) == null) return
        if (indicating === link) indicating = null
        // Two logical links can share one physical connection. Removing one must not take down the other.
        val shared = links.values.any { it.device == link.device }
        if (link.role == LinkRole.PERIPHERAL) {
            incoming.remove(link.device, link)
            if (!shared) runCatching { server?.cancelConnection(link.device) }
        } else {
            val client = link.client
            link.client = null
            if (client != null) {
                if (shared && active) parked.add(link.device to client) else closeClient(client)
            }
        }
        if (!shared) releaseParked(link.device)
        if (link.phase == Phase.READY) event(TransportEvent.PeerLost(link.handle))
        if (reason != null) event(TransportEvent.Error(reason))
        if (active) {
            val failures = if (link.phase == Phase.READY) 1 else ((backoffs[link.device]?.failures ?: 0) + 1).coerceAtMost(5)
            backoffs.remove(link.device)
            backoffs[link.device] = Backoff(failures, now() + minOf(30_000L, 1_000L shl failures) + Random.nextLong(500))
            if (backoffs.size > 32) backoffs.remove(backoffs.keys.first())
            pumpPeripheral()
        }
    }

    private fun closeClient(client: BluetoothGatt) {
        runCatching { client.disconnect() }
        runCatching { client.close() }
    }

    private fun releaseParked(device: BluetoothDevice) {
        parked.filter { it.first == device }.forEach { closeClient(it.second) }
        parked.removeAll { it.first == device }
    }

    private fun readySessions() =
        links.values.filter { it.phase == Phase.READY }.mapNotNullTo(mutableSetOf()) { it.wire?.peer }

    private fun prepareWire(link: Link) {
        link.wire = LabLink(
            session, link.mtu, ledger, ::now,
            { event(TransportEvent.FrameReceived(link.handle, it)) },
            { number, elapsed -> event(TransportEvent.LinkAccepted(link.handle, number, elapsed)) },
        ).also { wire ->
            if (profile != org.offlinemesh.core.Profile.FIXTURE) {
                wire.configureMesh(profile) { onMesh(link.handle, it) }
            }
        }
    }

    private fun updateMtu(link: Link, mtu: Int) {
        if (mtu !in ValueSize.DEFAULT_MTU..517 || link.wire?.updateMtu(mtu) == false) {
            drop(link, "ATT MTU fell during protocol setup or transfer")
        } else {
            link.mtu = mtu
        }
    }

    private fun receive(link: Link, packet: ByteArray) {
        if (link.wire?.receive(packet) != true) {
            drop(link, "Incompatible or malformed lab frame")
            return
        }
        // Learn it now: the other end may close a duplicate before this link reaches READY.
        link.wire?.peer?.let { addresses.remember(link.device.address, it) }
        checkReady(link)
        pump(link)
    }

    private fun checkReady(link: Link) {
        if (link.phase != Phase.HELLO || link.wire?.ready != true) return
        val peer = checkNotNull(link.wire?.peer)
        val duplicate = links.values.firstOrNull {
            it !== link && it.phase == Phase.READY && it.wire?.peer == peer
        }
        if (duplicate != null) {
            if (!replacesExisting(link.role, duplicate.role, session, peer)) {
                drop(link, "Closed duplicate link")
                return
            }
            drop(duplicate, "Replaced duplicate link")
        }
        advance(link, Phase.READY)
        backoffs.remove(link.device)
        event(TransportEvent.PeerReady(link.handle, peer, link.role, link.mtu, checkNotNull(link.wire).sendLimit, link.rssi))
    }

    private fun pump(link: Link) {
        if (links[link.handle] !== link || (link.phase != Phase.HELLO && link.phase != Phase.READY) ||
            link.writeDeadline != 0L || (link.role == LinkRole.PERIPHERAL && indicating != null)
        ) return
        val packet = link.wire?.nextPacket() ?: return
        link.writeDeadline = now() + WRITE_MS
        val started = if (link.role == LinkRole.CENTRAL) {
            write(link, packet)
        } else {
            indicating = link
            indicate(link.device, packet)
        }
        if (!started) drop(link, "GATT rejected a chunk operation")
    }

    private fun pumpPeripheral() {
        if (indicating != null) return
        for (link in incoming.values.toList()) {
            pump(link)
            if (indicating != null) return
        }
    }

    private fun chunkComplete(link: Link, status: Int) {
        if (link.writeDeadline == 0L) return
        link.writeDeadline = 0
        if (status != BluetoothGatt.GATT_SUCCESS) {
            drop(link, "GATT chunk operation failed (status ${status})")
            return
        }
        link.wire?.packetSent()
        checkReady(link)
        if (link.role == LinkRole.PERIPHERAL) pumpPeripheral() else pump(link)
    }

    private val scanCallbacks = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = dispatch {
            val time = now()
            if (!advertising || !result.isConnectable || time < nextConnect ||
                links.size >= MAX_LINKS || links.values.any {
                    it.device == result.device || (it.role == LinkRole.CENTRAL && it.phase != Phase.READY)
                } || time < (backoffs[result.device]?.until ?: 0) ||
                addresses.isAlreadyLinked(result.device.address, readySessions())
            ) return@dispatch
            // Fresh scan results drive attempts. Jitter gives an inbound central a chance to connect first.
            nextConnect = time + 1_000 + Random.nextLong(1_000)
            event(TransportEvent.PeerSeen(result.rssi))
            val link = newLink(result.device, LinkRole.CENTRAL, Phase.CONNECTING)
            link.rssi = result.rssi
            link.client = result.device.connectGatt(context, false, clientCallbacks(link), BluetoothDevice.TRANSPORT_LE)
            if (link.client == null) drop(link, "Could not open GATT client")
        }

        override fun onScanFailed(errorCode: Int) = dispatch { fatal("Filtered scan failed (code ${errorCode})") }
    }

    private val advertiseCallbacks = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) = dispatch {
            advertising = true
            nextConnect = now() + Random.nextLong(350, 1_400)
            event(TransportEvent.Status("Filtered scan and connectable advertising active"))
        }

        override fun onStartFailure(errorCode: Int) = dispatch { fatal("Advertising failed (code ${errorCode})") }
    }

    private val serverCallbacks = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) = dispatch {
            if (status != BluetoothGatt.GATT_SUCCESS || service.uuid != SERVICE) {
                fatal("GATT service registration failed (status ${status})")
                return@dispatch
            }
            val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
            scanner?.startScan(listOf(filter), settings, scanCallbacks)
            advertiser?.startAdvertising(
                AdvertiseSettings.Builder().setConnectable(true).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).build(),
                AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build(),
                advertiseCallbacks,
            )
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) = dispatch {
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                admission.disconnected(device)
                incoming[device]?.let { drop(it, "Peripheral link disconnected (status ${status})") }
            } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                // Also reported for our own outgoing connections. No link exists until it subscribes.
                admission.connected(device)
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) = dispatch {
            if (mtu in ValueSize.DEFAULT_MTU..517) admission.mtuChanged(device, mtu)
            incoming[device]?.let { updateMtu(it, mtu) }
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) =
            dispatch {
                val link = incoming[device]
                if (descriptor.uuid != CCCD || descriptor.characteristic.uuid != TX || offset != 0) {
                    server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null)
                    return@dispatch
                }
                val value = if (link?.wire != null) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
            }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val enable = value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
            val disable = value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
            dispatch {
                val link = incoming[device]
                var valid = descriptor.uuid == CCCD && descriptor.characteristic.uuid == TX &&
                    !preparedWrite && responseNeeded && offset == 0 && (enable || disable)
                val decision = if (valid && enable) admission.subscribe(device, link != null, links.size) else null
                if (decision == ServerAdmission.Decision.Full) valid = false
                val responded = responseNeeded && server?.sendResponse(
                    device, requestId, if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, 0, null,
                ) == true
                if (!valid || !responded) return@dispatch
                if (disable) {
                    if (link != null) drop(link, "Peer disabled indications")
                } else if (decision is ServerAdmission.Decision.Admit) {
                    val admitted = newLink(device, LinkRole.PERIPHERAL, Phase.HELLO)
                    incoming[device] = admitted
                    admitted.mtu = decision.mtu
                    prepareWire(admitted)
                    pump(admitted)
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val packet = value.takeIf { it.size in 11..512 }?.copyOf()
            dispatch {
                val link = incoming[device]
                val valid = link?.wire != null && characteristic.uuid == RX &&
                    !preparedWrite && responseNeeded && offset == 0 && packet != null
                val responded = responseNeeded && server?.sendResponse(
                    device, requestId, if (valid) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE, 0, null,
                ) == true
                if (valid && responded) receive(link, packet)
            }
        }

        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) = dispatch {
            server?.sendResponse(device, requestId, BluetoothGatt.GATT_FAILURE, 0, null)
            Unit
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) = dispatch {
            val link = indicating ?: return@dispatch
            if (link.device == device) {
                indicating = null
                chunkComplete(link, status)
            }
        }
    }

    private fun clientCallbacks(link: Link) = object : BluetoothGattCallback() {
        private fun current(gatt: BluetoothGatt, work: () -> Unit) = dispatch {
            if (links[link.handle] === link && link.client === gatt) work()
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = current(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                drop(link, "Central link disconnected (status ${status})")
            } else if (newState == BluetoothProfile.STATE_CONNECTED && link.phase == Phase.CONNECTING) {
                advance(link, Phase.MTU)
                // Android 14+ asks for 517 whatever is requested here. ValueSize decides what is sent.
                if (!gatt.requestMtu(185)) discover(link, gatt)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = current(gatt) {
            if (status == BluetoothGatt.GATT_SUCCESS) updateMtu(link, mtu)
            if (link.phase == Phase.MTU && links[link.handle] === link) discover(link, gatt)
        }

        override fun onServiceChanged(gatt: BluetoothGatt) = dispatch {
            // Seen when the peer's lab stops or restarts: no disconnect follows, and the handles and
            // subscription are stale. Every link to that device is dead, so a parked client counts too.
            if (link.client !== gatt && parked.none { it.second === gatt }) return@dispatch
            links.values.filter { it.device == link.device }.forEach { drop(it, "Peer GATT service changed") }
            releaseParked(link.device)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = current(gatt) {
            if (link.phase != Phase.DISCOVERY) return@current
            val service = gatt.getService(SERVICE)
            val rx = service?.getCharacteristic(RX)
            val tx = service?.getCharacteristic(TX)
            val cccd = tx?.getDescriptor(CCCD)
            if (status != BluetoothGatt.GATT_SUCCESS || rx == null || tx == null || cccd == null ||
                rx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 ||
                tx.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE == 0 ||
                !gatt.setCharacteristicNotification(tx, true)
            ) {
                drop(link, "Peer lab service or indication support unavailable (status ${status})")
                return@current
            }
            link.rx = rx
            prepareWire(link)
            advance(link, Phase.SUBSCRIBE)
            if (!subscribe(gatt, cccd)) drop(link, "GATT rejected indication subscription")
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = current(gatt) {
            if (link.phase != Phase.SUBSCRIBE || descriptor.uuid != CCCD || descriptor.characteristic.uuid != TX) return@current
            if (status != BluetoothGatt.GATT_SUCCESS) {
                drop(link, "Indication subscription failed (status ${status})")
                return@current
            }
            advance(link, Phase.HELLO)
            checkReady(link)
            pump(link)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
            current(gatt) { if (characteristic.uuid == RX) chunkComplete(link, status) }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            val packet = value.takeIf { it.size in 11..512 }?.copyOf()
            current(gatt) {
                if (characteristic.uuid != TX) return@current
                if (packet != null) receive(link, packet) else drop(link, "Invalid indication size")
            }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                onCharacteristicChanged(gatt, characteristic, characteristic.value ?: byteArrayOf())
            }
        }
    }

    private fun discover(link: Link, gatt: BluetoothGatt) {
        advance(link, Phase.DISCOVERY)
        if (!gatt.discoverServices()) drop(link, "Could not start service discovery")
    }

    @Suppress("DEPRECATION")
    private fun subscribe(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor): Boolean {
        val value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = value
            gatt.writeDescriptor(descriptor)
        }
    }

    @Suppress("DEPRECATION")
    private fun indicate(device: BluetoothDevice, value: ByteArray): Boolean {
        val gattServer = server ?: return false
        return if (Build.VERSION.SDK_INT >= 33) {
            gattServer.notifyCharacteristicChanged(device, serviceTx, true, value) == BluetoothStatusCodes.SUCCESS
        } else {
            serviceTx.value = value
            gattServer.notifyCharacteristicChanged(device, serviceTx, true)
        }
    }

    @Suppress("DEPRECATION")
    private fun write(link: Link, value: ByteArray): Boolean {
        val gatt = link.client ?: return false
        val rx = link.rx ?: return false
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(rx, value, type) == BluetoothStatusCodes.SUCCESS
        } else {
            rx.writeType = type
            rx.value = value
            gatt.writeCharacteristic(rx)
        }
    }
}
