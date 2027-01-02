package org.offlinemesh.core

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

object Limits {
    const val LIFE = 86_400_000L
    const val SKEW = 300_000L
    const val LINKS = 6
    const val ROWS = 256
    const val SEEN = 4096
    /** Most records kept for envelopes this phone carried for others. */
    const val RELAYED = SEEN / 2
    const val PEERS = 16
    const val TRIES = 8
    /** Direct attempts spread over the 24-hour envelope life; relay offers still stop at TRIES. */
    const val DIRECT_TRIES = 32
    const val TIMEOUT = 30_000L
    /** Extra wait before resending a text that was accepted but has no receipt yet. */
    const val RECEIPT_WAIT = 570_000L
    const val TEXT = 1024
    /** Largest structured (non-text) body. Fits the 2048-byte envelope body with its headers. */
    const val STRUCTURED = 1792
    /** Leading payload byte for structured content. It never occurs in UTF-8 text. */
    const val MARK: Byte = -1
    /** Newest endpoint messages kept for display. */
    const val HISTORY = 512
}

enum class Profile(val wire: Int) { FIXTURE(0), MESH_LAB(1), SECURE(2) }
enum class Kind { TEXT, RECEIPT }

/** Value equality for opaque binary IDs. No implicit diagnostic rendering. */
class Id(bytes: ByteArray) {
    private val data = bytes.copyOf()
    val size get() = data.size
    fun bytes() = data.copyOf()
    override fun equals(other: Any?) = other is Id && data.contentEquals(other.data)
    override fun hashCode() = data.contentHashCode()

    companion object {
        private val random = SecureRandom()
        fun fresh() = Id(ByteArray(16).also(random::nextBytes))
        fun digest(data: ByteArray) = Id(MessageDigest.getInstance("SHA-256").digest(data))
    }
}

data class Header(
    val profile: Profile,
    val kind: Kind,
    val id: Id,
    val origin: Id,
    val destination: Id,
    val created: Long,
    val lifetime: Long = Limits.LIFE,
    val maxLinks: Int = Limits.LINKS,
) {
    init {
        require(profile != Profile.FIXTURE && id.size == 16)
        require(origin.size == 32 && destination.size == 32 && origin != destination)
        require(created in 1..Long.MAX_VALUE - Limits.LIFE - Limits.SKEW)
        require(lifetime in 1..Limits.LIFE && maxLinks in 1..Limits.LINKS)
    }

    fun encode(): ByteArray = ByteBuffer.allocate(100)
        .put(1).put(profile.wire.toByte()).put(kind.ordinal.toByte())
        .put(id.bytes()).put(origin.bytes()).put(destination.bytes())
        .putLong(created).putLong(lifetime).put(maxLinks.toByte()).array()
}

internal fun ByteBuffer.readId(size: Int) = Id(ByteArray(size).also { get(it) })

class Envelope(val header: Header, val body: Id, val signature: Id) {
    init {
        require(body.size in 1..2048)
        require(signature.size == if (header.profile == Profile.SECURE) 64 else 0)
    }

    fun encode(): ByteArray = ByteBuffer.allocate(104 + body.size + signature.size)
        .put(header.encode()).putShort(body.size.toShort()).put(body.bytes())
        .putShort(signature.size.toShort()).put(signature.bytes()).array()

    val digest by lazy { Id.digest(encode()) }

    companion object {
        fun decode(bytes: ByteArray): Envelope? = runCatching {
            require(bytes.size in 105..2216)
            val b = ByteBuffer.wrap(bytes)
            require(b.get().toInt() == 1)
            val header = Header(
                Profile.entries[b.get().toInt()], Kind.entries[b.get().toInt()],
                b.readId(16), b.readId(32), b.readId(32), b.long, b.long, b.get().toInt(),
            )
            val size = b.short.toInt()
            require(size in 1..2048 && size <= b.remaining() - 2)
            val body = b.readId(size)
            require(b.short.toInt() == b.remaining())
            Envelope(header, body, b.readId(b.remaining()))
        }.getOrNull()
    }
}

/** An opened body. [history] is null for structured content, which is not a private text. */
class Opened(val data: ByteArray, val history: ByteArray?)

/** Only the local endpoint can open a body. Relay policy never calls open. */
interface Endpoint {
    val identity: Id
    val profile: Profile
    fun pinned(destination: Id): Boolean
    /** Receipts may also go to a sender whose message was accepted before they were saved. */
    fun answerable(destination: Id): Boolean = pinned(destination)
    /** Stage admission metadata without changing durable or in-memory state. */
    fun prepareAdmission(envelope: Envelope): Admission? = null
    fun seal(header: Header, payload: ByteArray): Envelope
    fun open(envelope: Envelope): Opened?
}

/** Persist in the inbox transaction, then publish to endpoint memory after commit. */
interface Admission {
    fun persist()
    fun committed()

    companion object {
        /** Several effects that commit together, or null when there are none. */
        fun all(parts: List<Admission>): Admission? = if (parts.isEmpty()) null else object : Admission {
            override fun persist() = parts.forEach { it.persist() }
            override fun committed() = parts.forEach { it.committed() }
        }
    }
}

sealed interface MeshFrame {
    data class Hello(val node: Id, val relay: Boolean) : MeshFrame
    data class Offer(val id: Id, val digest: Id, val hops: Int) : MeshFrame
    data class Request(val id: Id) : MeshFrame
    data class Transfer(val envelope: Envelope, val hops: Int, val age: Long) : MeshFrame
    data class Commit(val id: Id, val digest: Id) : MeshFrame
    data class Reject(val id: Id) : MeshFrame
    /** An opt-in topology report. Never routed or stored as a message. */
    class Report(val bytes: ByteArray) : MeshFrame

    // Public channel items. Signed and readable by anyone; never part of private routing.
    data class PublicOffer(val item: Id, val channel: Id) : MeshFrame
    data class PublicRequest(val item: Id) : MeshFrame
    class PublicItem(val hops: Int, val bytes: ByteArray) : MeshFrame

    companion object {
        const val PUBLIC_BYTES = 1400
        const val PUBLIC_LINKS = 4
    }
}

object MeshWire {
    fun encode(frame: MeshFrame): ByteArray {
        val b = ByteBuffer.allocate(2304).put(1)
        when (frame) {
            is MeshFrame.Hello -> b.put(1).put(frame.node.bytes()).put(if (frame.relay) 1 else 0)
            is MeshFrame.Offer -> b.put(2).put(frame.id.bytes()).put(frame.digest.bytes()).put(frame.hops.toByte())
            is MeshFrame.Request -> b.put(3).put(frame.id.bytes())
            is MeshFrame.Transfer -> b.put(4).put(frame.hops.toByte()).putLong(frame.age).put(frame.envelope.encode())
            is MeshFrame.Commit -> b.put(5).put(frame.id.bytes()).put(frame.digest.bytes())
            is MeshFrame.Reject -> b.put(6).put(frame.id.bytes())
            is MeshFrame.Report -> b.put(7).put(frame.bytes)
            is MeshFrame.PublicOffer -> b.put(8).put(frame.item.bytes()).put(frame.channel.bytes())
            is MeshFrame.PublicRequest -> b.put(9).put(frame.item.bytes())
            is MeshFrame.PublicItem -> b.put(10).put(frame.hops.toByte()).put(frame.bytes)
        }
        return b.array().copyOf(b.position())
    }

    fun decode(bytes: ByteArray): MeshFrame? = runCatching {
        require(bytes.size in 2..2304)
        val b = ByteBuffer.wrap(bytes)
        require(b.get().toInt() == 1)
        val result = when (b.get().toInt()) {
            1 -> MeshFrame.Hello(b.readId(32), b.get().toInt().also { require(it in 0..1) } == 1)
            2 -> MeshFrame.Offer(b.readId(16), b.readId(32), b.get().toInt().also { require(it in 1..Limits.LINKS) })
            3 -> MeshFrame.Request(b.readId(16))
            4 -> {
                val hops = b.get().toInt()
                val age = b.long
                val envelope = requireNotNull(Envelope.decode(ByteArray(b.remaining()).also { b.get(it) }))
                require(hops in 1..envelope.header.maxLinks && age in 0 until envelope.header.lifetime)
                MeshFrame.Transfer(envelope, hops, age)
            }
            5 -> MeshFrame.Commit(b.readId(16), b.readId(32))
            6 -> MeshFrame.Reject(b.readId(16))
            7 -> {
                require(b.remaining() in 1..Topology.MAX_BYTES)
                MeshFrame.Report(ByteArray(b.remaining()).also { b.get(it) })
            }
            8 -> MeshFrame.PublicOffer(b.readId(16), b.readId(16))
            9 -> MeshFrame.PublicRequest(b.readId(16))
            10 -> {
                val hops = b.get().toInt()
                require(hops in 1..MeshFrame.PUBLIC_LINKS && b.remaining() in 1..MeshFrame.PUBLIC_BYTES)
                MeshFrame.PublicItem(hops, ByteArray(b.remaining()).also { b.get(it) })
            }
            else -> error("Unknown mesh frame")
        }
        require(!b.hasRemaining())
        result
    }.getOrNull()
}
