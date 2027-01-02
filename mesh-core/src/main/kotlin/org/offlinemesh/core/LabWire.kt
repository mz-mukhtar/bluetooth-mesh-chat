package org.offlinemesh.core

import java.nio.ByteBuffer
import java.util.UUID

enum class FixtureKind(val label: String, private val bytes: ByteArray) {
    ASCII("ASCII", "BLE".encodeToByteArray()),
    UNICODE("Unicode", "Δ✓".encodeToByteArray()),
    MULTI_FRAGMENT("Multi-fragment", ByteArray(1024) { it.toByte() });

    val size: Int get() = bytes.size

    internal fun writeTo(buffer: ByteBuffer) {
        buffer.put(bytes)
    }

    internal fun matches(buffer: ByteBuffer): Boolean =
        buffer.remaining() == bytes.size && bytes.all { it == buffer.get() }
}

data class LabFixture(val number: Int, val kind: FixtureKind) {
    init {
        require(number > 0)
    }
}

internal sealed interface LabFrame {
    /** [maxValue] is the largest characteristic value the sender's end of the link can carry. */
    data class Hello(val session: UUID, val maxValue: Int, val profile: Profile = Profile.FIXTURE) : LabFrame
    class Mesh(val data: ByteArray) : LabFrame
    data class Payload(val fixture: LabFixture) : LabFrame
    data class Accepted(val number: Int) : LabFrame
    data object Error : LabFrame
}

internal object LabWire {
    const val VERSION = 1
    const val MAX_FRAME = 4096
    private const val HEADER = 4
    private const val BOTH_ROLES = 3

    fun encode(frame: LabFrame): ByteArray = when (frame) {
        is LabFrame.Hello -> frame(1, 22).apply {
            put(linkMode(frame.profile).toByte())
            putLong(frame.session.mostSignificantBits)
            putLong(frame.session.leastSignificantBits)
            putShort(MAX_FRAME.toShort())
            put(BOTH_ROLES.toByte())
            putShort(frame.maxValue.toShort())
        }.array()
        is LabFrame.Mesh -> frame(8, frame.data.size).put(frame.data).array()
        is LabFrame.Payload -> frame(7, 5 + frame.fixture.kind.size).apply {
            putInt(frame.fixture.number)
            put((frame.fixture.kind.ordinal + 1).toByte())
            frame.fixture.kind.writeTo(this)
        }.array()
        is LabFrame.Accepted -> frame(5, 4).putInt(frame.number).array()
        LabFrame.Error -> frame(6, 1).put(1.toByte()).array()
    }

    private fun frame(type: Int, size: Int) = ByteBuffer.allocate(HEADER + size)
        .put(VERSION.toByte()).put(type.toByte()).putShort(size.toShort())

    /**
     * The greeting's mode byte. Secure links moved from 2 to 3 when 0.6 added new frame types, so a
     * 0.5.0 phone and a 0.6 phone refuse the link instead of failing on an unknown frame later.
     * The envelope format, and so every stored message, is unchanged.
     */
    private fun linkMode(profile: Profile) = if (profile == Profile.SECURE) 3 else profile.wire

    fun decode(bytes: ByteArray): LabFrame? {
        if (bytes.size !in HEADER..MAX_FRAME) return null
        val buffer = ByteBuffer.wrap(bytes)
        if (buffer.get().toInt() != VERSION) return null
        val type = buffer.get().toInt()
        val size = buffer.short.toInt()
        if (size != buffer.remaining()) return null
        return when (type) {
            1 -> {
                if (size != 22) return null
                val mode = buffer.get().toInt()
                val profile = Profile.entries.firstOrNull { linkMode(it) == mode } ?: return null
                val session = UUID(buffer.long, buffer.long)
                if (buffer.short.toInt() != MAX_FRAME || buffer.get().toInt() != BOTH_ROLES) return null
                val maxValue = buffer.short.toInt()
                if (maxValue !in ValueSize.BASELINE..Chunks.MAX_VALUE) return null
                LabFrame.Hello(session, maxValue, profile)
            }
            8 -> if (size in 2..2304) LabFrame.Mesh(ByteArray(size).also { buffer.get(it) }) else null
            5 -> if (size == 4) buffer.int.takeIf { it > 0 }?.let(LabFrame::Accepted) else null
            6 -> if (size == 1 && buffer.get().toInt() != 0) LabFrame.Error else null
            7 -> {
                if (size < 5) return null
                val number = buffer.int
                val kind = FixtureKind.entries.getOrNull(buffer.get().toInt() - 1) ?: return null
                if (number <= 0 || !kind.matches(buffer)) return null
                LabFrame.Payload(LabFixture(number, kind))
            }
            else -> null
        }
    }
}

internal object Chunks {
    const val HEADER = 10
    const val MAX_COUNT = 512
    const val MAX_VALUE = 512

    fun split(frame: ByteArray, id: Int, valueLimit: Int): List<ByteArray> {
        require(frame.size in 1..LabWire.MAX_FRAME && id > 0 && valueLimit in 20..MAX_VALUE)
        val capacity = valueLimit - HEADER
        val count = (frame.size + capacity - 1) / capacity
        require(count <= MAX_COUNT)
        return List(count) { index ->
            val start = index * capacity
            val size = minOf(capacity, frame.size - start)
            ByteBuffer.allocate(HEADER + size)
                .put(LabWire.VERSION.toByte()).put(0.toByte()).putInt(id)
                .putShort(index.toShort()).putShort(count.toShort()).put(frame, start, size).array()
        }
    }
}

internal sealed interface AssemblyResult {
    data object Pending : AssemblyResult
    data object Invalid : AssemblyResult
    data class Complete(val bytes: ByteArray) : AssemblyResult
}

internal class Assembly {
    private class Transfer(val id: Int, val count: Int, val chunkSize: Int, val startedAt: Long) {
        val chunks = mutableListOf<ByteArray>()
        var size = 0
    }

    private var current: Transfer? = null
    private var completed: Transfer? = null

    fun expired(now: Long): Boolean = current?.let { now - it.startedAt >= 30_000 } == true

    fun push(packet: ByteArray, now: Long): AssemblyResult {
        if (expired(now) || packet.size !in (Chunks.HEADER + 1)..Chunks.MAX_VALUE) return AssemblyResult.Invalid
        val buffer = ByteBuffer.wrap(packet)
        if (buffer.get().toInt() != LabWire.VERSION || buffer.get().toInt() != 0) return AssemblyResult.Invalid
        val id = buffer.int
        val index = buffer.short.toInt()
        val count = buffer.short.toInt()
        if (id < 1 || count !in 1..Chunks.MAX_COUNT || index !in 0 until count) return AssemblyResult.Invalid
        val last = completed
        if (last != null && last.id == id) return duplicate(last, index, packet)
        val transfer = current ?: run {
            if (index != 0 || id != (last?.id ?: 0) + 1) return AssemblyResult.Invalid
            Transfer(id, count, buffer.remaining(), now).also { current = it }
        }
        if (transfer.id != id || transfer.count != count) return AssemblyResult.Invalid
        if (index < transfer.chunks.size) return duplicate(transfer, index, packet)
        val size = buffer.remaining()
        if (index != transfer.chunks.size || size > transfer.chunkSize ||
            (index < count - 1 && size != transfer.chunkSize) || transfer.size + size > LabWire.MAX_FRAME
        ) return AssemblyResult.Invalid

        transfer.chunks.add(packet.copyOf())
        transfer.size += size
        if (transfer.chunks.size < count) return AssemblyResult.Pending
        val frame = ByteBuffer.allocate(transfer.size)
        for (chunk in transfer.chunks) frame.put(chunk, Chunks.HEADER, chunk.size - Chunks.HEADER)
        completed = transfer
        current = null
        return AssemblyResult.Complete(frame.array())
    }

    private fun duplicate(transfer: Transfer, index: Int, packet: ByteArray): AssemblyResult =
        if (transfer.chunks.getOrNull(index)?.contentEquals(packet) == true) AssemblyResult.Pending
        else AssemblyResult.Invalid
}
