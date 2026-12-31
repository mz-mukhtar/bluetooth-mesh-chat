package org.offlinemesh.core

@JvmInline
value class PeerHandle(val value: Int)

enum class LinkRole { CENTRAL, PERIPHERAL }

sealed interface TransportEvent {
    data class Status(val message: String) : TransportEvent
    data class Error(val message: String) : TransportEvent
    data class PeerSeen(val rssi: Int) : TransportEvent
    data class PeerReady(
        val peer: PeerHandle,
        val alias: String,
        val role: LinkRole,
        val mtu: Int,
    ) : TransportEvent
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
