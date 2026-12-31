package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LabWireTest {
    @Test
    fun referenceFixtureAndAllKindsRoundTrip() {
        val fixture = LabFrame.Payload(LabFixture(1, FixtureKind.ASCII))
        assertArrayEquals(byteArrayOf(1, 7, 0, 8, 0, 0, 0, 1, 1, 66, 76, 69), LabWire.encode(fixture))
        assertArrayEquals(byteArrayOf(1, 5, 0, 4, 0, 0, 0, 1), LabWire.encode(LabFrame.Accepted(1)))
        for (kind in FixtureKind.entries) {
            val frame = LabFrame.Payload(LabFixture(20, kind))
            assertEquals(frame, LabWire.decode(LabWire.encode(frame)))
        }
        val hello = LabFrame.Hello(UUID(9, 10), 180)
        assertEquals(hello, LabWire.decode(LabWire.encode(hello)))
    }

    @Test
    fun rejectsMalformedFramesAndChangedFixtureBytes() {
        val fixture = LabWire.encode(LabFrame.Payload(LabFixture(1, FixtureKind.UNICODE)))
        assertNull(LabWire.decode(fixture.copyOf(fixture.size - 1)))
        assertNull(LabWire.decode(fixture + 0.toByte()))
        assertNull(LabWire.decode(fixture.copyOf().apply { this[0] = 0 }))
        assertNull(LabWire.decode(fixture.copyOf().apply { this[1] = 2 }))
        assertNull(LabWire.decode(fixture.copyOf().apply { this[lastIndex] = 0 }))
        assertNull(LabWire.decode(ByteArray(4097)))
    }

    @Test
    fun reassemblesMaximumAtDefaultMtuAndSuppressesIdenticalChunkRepeats() {
        val bytes = ByteArray(4096) { it.toByte() }
        val packets = Chunks.split(bytes, 1, 20)
        assertEquals(410, packets.size)
        val assembly = Assembly()
        for (packet in packets.dropLast(1)) {
            assertEquals(AssemblyResult.Pending, assembly.push(packet, 0))
            assertEquals(AssemblyResult.Pending, assembly.push(packet, 0))
        }
        val result = assembly.push(packets.last(), 0) as AssemblyResult.Complete
        assertArrayEquals(bytes, result.bytes)
        assertEquals(AssemblyResult.Pending, assembly.push(packets.last(), 0))
        val oversized = packets.last().copyOf(packets.last().size + 1)
        assertEquals(AssemblyResult.Invalid, assembly.push(oversized, 0))
    }

    @Test
    fun rejectsGapsConflictsAndExpiredAssemblies() {
        val packets = Chunks.split(ByteArray(40), 1, 20)
        val assembly = Assembly()
        assertEquals(AssemblyResult.Invalid, assembly.push(packets[1], 0))
        assertEquals(AssemblyResult.Pending, assembly.push(packets[0], 0))
        val conflict = packets[0].copyOf().apply { this[lastIndex] = 1 }
        assertEquals(AssemblyResult.Invalid, assembly.push(conflict, 1))
        assertFalse(assembly.expired(29_999))
        assertTrue(assembly.expired(30_000))
        assertEquals(AssemblyResult.Invalid, assembly.push(packets[1], 30_000))
        assertEquals(AssemblyResult.Invalid, Assembly().push(packets[0].copyOf().apply { this[9] = 0 }, 0))
    }
}
