package org.offlinemesh.chat

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.TransportEvent

internal data class LabState(
    val mesh: MeshSession? = null,
    val active: Boolean = false,
    val alias: String? = null,
    val status: String = "Stopped",
    val lockRun: String? = null,
    val peers: Map<PeerHandle, TransportEvent.PeerReady> = emptyMap(),
    val events: List<String> = emptyList(),
    val discoveryObservations: Int = 0,
    val latestScanRssi: Int? = null,
)

internal object LabConsole {
    private val current = MutableStateFlow(LabState())
    val state = current.asStateFlow()
    private var startedAt = 0L

    fun start(alias: String) {
        startedAt = SystemClock.elapsedRealtime()
        current.value = LabState(active = true, alias = alias, status = "Starting Bluetooth lab")
    }

    fun mesh(session: MeshSession) = current.update { it.copy(mesh = session) }

    fun status(text: String) = current.update { it.copy(status = text) }

    fun stop() = current.update { it.copy(mesh = null, active = false, status = "Stopped", lockRun = null,
        peers = emptyMap(), discoveryObservations = 0, latestScanRssi = null) }

    fun lockRun(text: String?) = current.update { it.copy(lockRun = text) }

    fun note(text: String) {
        val seconds = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0) / 1_000
        current.update { it.copy(events = (listOf("+${seconds}s · $text") + it.events).take(240)) }
    }

    private fun peerLabel(handle: PeerHandle): String =
        current.value.peers[handle]?.alias ?: "link ${handle.value}"

    fun onEvent(event: TransportEvent, locked: Boolean) {
        val lockLabel = if (locked) " · screen off and locked" else ""
        val line = when (event) {
            is TransportEvent.Status -> {
                status(event.message)
                event.message
            }
            is TransportEvent.Error -> event.message
            is TransportEvent.PeerSeen -> {
                current.update { it.copy(discoveryObservations = (it.discoveryObservations + 1).coerceAtMost(1_000_000),
                    latestScanRssi = event.rssi) }
                "Service seen · ${event.rssi} dBm$lockLabel"
            }
            is TransportEvent.PeerReady -> {
                current.update { it.copy(peers = it.peers + (event.peer to event)) }
                "Ready · link ${event.peer.value} · ${event.alias} · ${event.role.name.lowercase()} · MTU ${event.mtu} · chunk ${event.chunk}$lockLabel"
            }
            is TransportEvent.PeerLost -> {
                val label = peerLabel(event.peer)
                current.update { it.copy(peers = it.peers - event.peer) }
                "Disconnected · $label"
            }
            is TransportEvent.FrameReceived ->
                "Rx #${event.fixture.number} · ${event.fixture.kind.label} · ${event.fixture.kind.size} B · ${peerLabel(event.peer)}$lockLabel"
            is TransportEvent.LinkAccepted ->
                "Lab link accepted #${event.number} · ${event.elapsedMs} ms · ${peerLabel(event.peer)}$lockLabel"
        }
        note(line)
    }
}
