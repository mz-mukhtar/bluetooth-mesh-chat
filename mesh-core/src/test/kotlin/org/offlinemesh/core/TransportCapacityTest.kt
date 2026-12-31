package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/**
 * Links joined by a radio that carries only what the connection's real ATT MTU allows, whatever each
 * end was told. The smaller report is taken as real: on the test devices the client said 517, the
 * server said 512, and 512-byte writes failed.
 */
class TransportCapacityTest {
    private var now = 0L

    private inner class End(session: UUID, mtu: Int) {
        val received = mutableListOf<LabFixture>()
        val accepted = mutableListOf<Int>()
        val sizes = mutableListOf<Int>()
        val link = LabLink(session, mtu, FixtureLedger(), { now }, { received.add(it) }, { n, _ -> accepted.add(n) })
    }

    private inner class Radio(mtuA: Int, mtuB: Int, actualMtu: Int = minOf(mtuA, mtuB)) {
        val capacity = actualMtu - 3
        val a = End(UUID(1, 1), mtuA)
        val b = End(UUID(2, 2), mtuB)

        /** Moves one packet. False if [from] has nothing to send. An oversized packet fails the test. */
        fun step(from: End, to: End): Boolean {
            val packet = from.link.nextPacket() ?: return false
            assertTrue("${packet.size} bytes on a link that carries $capacity", packet.size <= capacity)
            from.sizes.add(packet.size)
            assertTrue(to.link.receive(packet))
            from.link.packetSent()
            return true
        }

        fun drain() {
            repeat(2_000) {
                val forward = step(a, b)
                val back = step(b, a)
                if (!forward && !back) return
            }
            fail("Link never became idle")
        }

        fun exchangeLargeFixtures(number: Int) {
            val fixture = LabFixture(number, FixtureKind.MULTI_FRAGMENT)
            assertTrue(a.link.queue(fixture))
            assertTrue(b.link.queue(fixture))
            drain()
            assertEquals(fixture, a.received.last())
            assertEquals(fixture, b.received.last())
            assertEquals(number, a.accepted.last())
            assertEquals(number, b.accepted.last())
        }
    }

    @Test
    fun observedClient517AndServer512CarryOneKibibyteBothWays() {
        for (radio in listOf(Radio(517, 512), Radio(512, 517))) {
            radio.drain()
            radio.exchangeLargeFixtures(1)
            assertEquals(ValueSize.CAP, radio.a.link.sendLimit)
            assertEquals(ValueSize.CAP, (radio.a.sizes + radio.b.sizes).max())
        }
    }

    @Test
    fun everyMtuPairingFitsTheRealLink() {
        val mtus = listOf(23, 100, 185, 512, 517)
        for (mtuA in mtus) for (mtuB in mtus) {
            val radio = Radio(mtuA, mtuB)
            radio.drain()
            radio.exchangeLargeFixtures(1)
            val expected = minOf(mtuA - 3, mtuB - 3, ValueSize.CAP)
            assertEquals("$mtuA/$mtuB", expected, radio.a.link.sendLimit)
            assertEquals("$mtuA/$mtuB", expected, radio.b.link.sendLimit)
        }
    }

    @Test
    fun helloFitsTheDefaultMtuWhateverEachEndWasTold() {
        val radio = Radio(517, 517, actualMtu = 23)
        radio.drain()
        assertTrue(radio.a.link.ready && radio.b.link.ready)
    }

    @Test
    fun oneKibibyteAndTheMaximumFrameSplitAtTheExpectedBoundaries() {
        fun count(frame: Int, limit: Int) = Chunks.split(ByteArray(frame), 1, limit).size
        assertEquals(7, count(1_033, ValueSize.CAP))
        assertEquals(104, count(1_033, ValueSize.BASELINE))
        assertEquals(1, count(170, ValueSize.CAP))
        assertEquals(2, count(171, ValueSize.CAP))
        assertEquals(25, count(LabWire.MAX_FRAME, ValueSize.CAP))
        assertEquals(410, count(LabWire.MAX_FRAME, ValueSize.BASELINE))
        for (limit in listOf(ValueSize.BASELINE, ValueSize.CAP)) {
            val frame = ByteArray(LabWire.MAX_FRAME) { (it * 7).toByte() }
            val assembly = Assembly()
            val result = Chunks.split(frame, 1, limit).map { assembly.push(it, 0) }.last()
            assertArrayEquals(frame, (result as AssemblyResult.Complete).bytes)
        }
    }

    @Test
    fun lateMtuReportRaisesTheLimitFromTheNextTransferOnly() {
        // The server's MTU report is missing when the link is set up, then arrives.
        val radio = Radio(517, 23, actualMtu = 517)
        radio.drain()
        assertEquals(20, radio.a.link.sendLimit)
        assertTrue(radio.b.link.queue(LabFixture(1, FixtureKind.MULTI_FRAGMENT)))
        assertTrue(radio.step(radio.b, radio.a))
        assertTrue(radio.b.link.updateMtu(517))
        radio.b.sizes.clear()
        radio.drain()
        assertEquals(20, radio.b.sizes.max())
        assertEquals(listOf(1), radio.b.accepted)

        radio.b.sizes.clear()
        assertTrue(radio.b.link.queue(LabFixture(2, FixtureKind.MULTI_FRAGMENT)))
        radio.drain()
        // The peer advertised 180, so this end may now use it. The peer was promised 20 and keeps to it.
        assertEquals(ValueSize.CAP, radio.b.sizes.max())
        assertEquals(20, radio.a.link.sendLimit)
        assertEquals(listOf(1, 2), radio.b.accepted)
    }

    @Test
    fun aLimitFallingBelowWhatIsInUseIsRefused() {
        val radio = Radio(517, 517)
        assertTrue(radio.a.link.updateMtu(23))
        assertTrue(radio.a.link.updateMtu(517))
        radio.drain()
        assertTrue(radio.a.link.updateMtu(512))
        assertTrue(radio.a.link.updateMtu(ValueSize.CAP + 3))
        assertFalse(radio.a.link.updateMtu(ValueSize.CAP + 2))
        assertTrue(radio.a.link.queue(LabFixture(1, FixtureKind.MULTI_FRAGMENT)))
        assertTrue(radio.step(radio.a, radio.b))
        assertFalse(radio.a.link.updateMtu(100))
        assertEquals(ValueSize.CAP, radio.a.link.sendLimit)
    }

    @Test
    fun aTruncatedFragmentIsNeverAccepted() {
        for (damaged in listOf(0, 3, 6)) {
            val radio = Radio(517, 512)
            radio.drain()
            assertTrue(radio.a.link.queue(LabFixture(1, FixtureKind.MULTI_FRAGMENT)))
            var index = 0
            var refused = false
            while (!refused) {
                val packet = radio.a.link.nextPacket() ?: break
                val delivered = if (index++ == damaged) packet.copyOf(packet.size - 3) else packet
                refused = !radio.b.link.receive(delivered)
                radio.a.link.packetSent()
            }
            assertTrue("fragment $damaged", refused)
            assertTrue(radio.b.received.isEmpty())
            assertNull(radio.b.link.nextPacket())
        }
    }

    @Test
    fun aLostFragmentLeavesTheFixtureUnacknowledgedUntilItExpires() {
        val radio = Radio(517, 512)
        radio.drain()
        assertTrue(radio.a.link.queue(LabFixture(1, FixtureKind.MULTI_FRAGMENT)))
        assertNotNull(radio.a.link.nextPacket())
        now = 30_000
        assertTrue(radio.a.link.expired())
        assertTrue(radio.a.accepted.isEmpty())
    }

    @Test
    fun aReplacementLinkAfterALossCarriesTheFixtureAgain() {
        Radio(517, 512).also { it.drain(); it.exchangeLargeFixtures(1) }
        Radio(517, 512).also { it.drain(); it.exchangeLargeFixtures(2) }
    }
}
