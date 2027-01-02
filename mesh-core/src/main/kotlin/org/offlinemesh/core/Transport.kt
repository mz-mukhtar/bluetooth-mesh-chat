package org.offlinemesh.core

import java.util.UUID

@JvmInline
value class PeerHandle(val value: Int)

enum class LinkRole { CENTRAL, PERIPHERAL }

sealed interface TransportEvent {
    data class Status(val message: String) : TransportEvent
    data class Error(val message: String) : TransportEvent
    data class PeerSeen(val rssi: Int) : TransportEvent
    data class PeerReady(
        val peer: PeerHandle,
        /** The peer's unverified per-start UUID. It stays the same across reconnects; [peer] does not. */
        val session: UUID,
        val role: LinkRole,
        val mtu: Int,
        /** Largest characteristic value this end will send to the peer. */
        val chunk: Int,
        /** Signal strength seen when this phone discovered the peer. Null when the peer connected in. */
        val rssi: Int? = null,
    ) : TransportEvent {
        val alias: String get() = session.toString().take(8)
    }
    data class PeerLost(val peer: PeerHandle) : TransportEvent
    data class FrameReceived(val peer: PeerHandle, val fixture: LabFixture) : TransportEvent
    data class LinkAccepted(val peer: PeerHandle, val number: Int, val elapsedMs: Long) : TransportEvent
}

interface Transport {
    fun start()
    fun stop()

    /** True if the direct link accepted the send request into its local operation queue. */
    fun send(peer: PeerHandle, fixture: LabFixture): Boolean
}
