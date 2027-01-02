package org.offlinemesh.chat

import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.util.Bytes
import org.offlinemesh.core.*

private fun verifyReport(key: ByteArray, signed: ByteArray, signature: ByteArray): Boolean = runCatching {
    val handle = KeysetHandle.newBuilder().addEntry(
        KeysetHandle.importKey(Ed25519PublicKey.create(Bytes.copyFrom(key))).withRandomId().makePrimary(),
    ).build()
    handle.primitive<PublicKeyVerify>().verify(signature, signed)
}.isSuccess

/**
 * This phone's side of the opt-in reports. The signing key lives only as long as the mesh session and
 * is unrelated to the identity key, so reports cannot be linked to a contact or across sessions.
 */
internal class TopologySharing(private val sharing: () -> Boolean) {
    val topology = Topology(::verifyReport)
    private val key = KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get())
    private val publicKey = Id((key.publicKeysetHandle.primary.key as Ed25519PublicKey).publicKeyBytes.toByteArray())
    private val signer = key.primitive<PublicKeySign>()
    val ownAlias = Topology.alias(publicKey)
    private var sequence = 0
    private var reportedAt: Long? = null

    /** The report to send to every direct link, or null when sharing is off or it is too soon. */
    fun due(links: List<MeshLink>, relay: Boolean, wall: Long, now: Long): ByteArray? {
        if (!sharing() || links.isEmpty()) return null
        if (reportedAt?.let { now - it < Topology.INTERVAL } == true) return null
        reportedAt = now
        val peers = links.mapNotNull { link ->
            topology.aliasOf(link.node)?.let { ReportedPeer(it, link.relay) }
        }.take(Topology.MAX_PEERS)
        val report = TopologyReport(publicKey, ++sequence, wall, relay,
            (links.size - peers.size).coerceIn(0, Topology.MAX_PEERS), peers)
        return Topology.encode(report, signer::sign)
    }

    /** Returns a copy to pass on once, if this phone shares reports itself and relays for others. */
    fun receive(link: Id, bytes: ByteArray, relay: Boolean, wall: Long, now: Long): ByteArray? =
        topology.accept(link, ownAlias, bytes, wall, now)?.forward?.takeIf { relay && sharing() }
}
