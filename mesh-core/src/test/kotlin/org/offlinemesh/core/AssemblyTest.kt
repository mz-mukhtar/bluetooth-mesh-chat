package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class AssemblyTest {
    private fun chunk(
        id: Int,
        index: Int = 0,
        count: Int = 1,
        size: Int = 10,
        version: Int = LabWire.VERSION,
        flags: Int = 0,
    ): ByteArray = ByteBuffer.allocate(10 + size)
        .put(version.toByte()).put(flags.toByte()).putInt(id)
        .putShort(index.toShort()).putShort(count.toShort()).array()

    private fun Assembly.pushAll(vararg packets: ByteArray) = packets.map { push(it, 0) }.last()

    private fun assertInvalid(vararg packets: ByteArray) =
        assertEquals(AssemblyResult.Invalid, Assembly().pushAll(*packets))

    @Test
    fun rejectsBadChunkHeadersAndSizes() {
        assertInvalid(chunk(1, version = 0))
        assertInvalid(chunk(1, flags = 1))
        assertInvalid(chunk(0))
        assertInvalid(chunk(-1))
        assertInvalid(chunk(1, count = 0))
        assertInvalid(chunk(1, count = 513))
        assertInvalid(chunk(1, index = 1, count = 1))
        assertInvalid(chunk(1, index = -1, count = 2))
        assertInvalid(chunk(1, size = 0))
        assertInvalid(chunk(1, size = 503))
        assertInvalid(ByteArray(0))
    }

    @Test
    fun requiresSequentialTransferIds() {
        assertInvalid(chunk(2))
        assertInvalid(chunk(1), chunk(3))
        assertInvalid(chunk(1), chunk(2), chunk(1))
        assertTrue(Assembly().pushAll(chunk(1), chunk(2), chunk(3)) is AssemblyResult.Complete)
    }

    @Test
    fun rejectsChangesPartWayThroughATransfer() {
        val first = chunk(1, count = 3)
        assertInvalid(first, chunk(2, index = 1, count = 3))
        assertInvalid(first, chunk(1, index = 1, count = 2))
        assertInvalid(first, chunk(1, index = 2, count = 3))
        assertInvalid(first, chunk(1, index = 1, count = 3, size = 9))
        assertInvalid(first, chunk(1, index = 1, count = 3, size = 11))
    }

    @Test
    fun rejectsATotalAboveTheFrameLimit() {
        val assembly = Assembly()
        for (index in 0 until 8) {
            assertEquals(AssemblyResult.Pending, assembly.push(chunk(1, index, 9, 502), 0))
        }
        assertEquals(AssemblyResult.Invalid, assembly.push(chunk(1, 8, 9, 502), 0))
    }

    @Test
    fun rejectsAChangedRepeatOfACompletedTransfer() {
        val packet = chunk(1)
        assertInvalid(packet, packet.copyOf().apply { this[lastIndex] = 1 })
    }

    @Test
    fun splitRefusesUnusableLimits() {
        val refused = listOf<() -> Unit>(
            { Chunks.split(ByteArray(8), 1, 19) },
            { Chunks.split(ByteArray(8), 1, 513) },
            { Chunks.split(ByteArray(8), 0, 20) },
            { Chunks.split(ByteArray(0), 1, 20) },
            { Chunks.split(ByteArray(4097), 1, 20) },
        )
        for (split in refused) assertThrows(IllegalArgumentException::class.java) { split() }
    }
}
