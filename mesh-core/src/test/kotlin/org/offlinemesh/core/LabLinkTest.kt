package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LabLinkTest {
    private val local = UUID(1, 1)
    private val remote = UUID(2, 2)
    private var now = 0L
    private val received = mutableListOf<LabFixture>()
    private val accepted = mutableListOf<Int>()
    private val ledger = FixtureLedger()

    private fun link(mtu: Int = 517) =
        LabLink(local, mtu, ledger, { now }, { received.add(it) }, { number, _ -> accepted.add(number) })

    /** Feeds frames to a link, numbering transfers from 1 as a real sender does. */
    private class Inbound(val link: LabLink) {
        private var transfer = 0

        fun deliver(frame: ByteArray): Boolean = Chunks.split(frame, ++transfer, 20).all(link::receive)

        fun deliver(frame: LabFrame): Boolean = deliver(LabWire.encode(frame))
    }

    private fun LabLink.drain(): List<ByteArray> {
        val packets = mutableListOf<ByteArray>()
        while (true) {
            packets.add(nextPacket() ?: return packets)
            packetSent()
        }
    }

    private fun readyPeer(session: UUID = remote): Inbound {
        val inbound = Inbound(link())
        inbound.link.drain()
        assertTrue(inbound.deliver(LabFrame.Hello(session, 180)))
        assertTrue(inbound.link.ready)
        return inbound
    }

    private fun payload(number: Int, kind: FixtureKind = FixtureKind.ASCII) =
        LabFrame.Payload(LabFixture(number, kind))

    @Test
    fun rejectsInvalidHello() {
        val hello = LabWire.encode(LabFrame.Hello(remote, 180))
        val invalid = listOf(
            LabWire.encode(LabFrame.Hello(local, 180)),
            hello.copyOf().apply { this[0] = 0 },
            hello.copyOf().apply { this[4] = 1 },
            hello.copyOf().apply { this[21] = 0x20 },
            hello.copyOf().apply { this[23] = 1 },
            hello.copyOf().apply { this[24] = 0; this[25] = 19 },
            hello.copyOf().apply { this[24] = 2; this[25] = 1 },
            hello.copyOf(hello.size - 1),
            hello + 0.toByte(),
        )
        for (frame in invalid) {
            val inbound = Inbound(link())
            inbound.link.drain()
            assertFalse(inbound.deliver(frame))
            assertNull(inbound.link.peer)
            assertFalse(inbound.link.ready)
        }
    }

    @Test
    fun rejectsARepeatedHelloAndKeepsTheFirstIdentity() {
        for (second in listOf(remote, UUID(3, 3))) {
            val inbound = readyPeer()
            assertFalse(inbound.deliver(LabFrame.Hello(second, 180)))
            assertEquals(remote, inbound.link.peer)
        }
    }

    @Test
    fun rejectsDataBeforeThePeerHello() {
        for (frame in listOf(payload(1), LabFrame.Accepted(1))) {
            val inbound = Inbound(link())
            inbound.link.drain()
            assertFalse(inbound.deliver(frame))
        }
        assertTrue(received.isEmpty())
        assertTrue(accepted.isEmpty())
    }

    @Test
    fun rejectsPayloadBeforeTheLocalHelloIsSubmitted() {
        val inbound = Inbound(link())
        assertTrue(inbound.deliver(LabFrame.Hello(remote, 180)))
        assertFalse(inbound.link.ready)
        assertFalse(inbound.deliver(payload(1)))
        assertTrue(received.isEmpty())
    }

    @Test
    fun errorFrameAndChangedFixtureKindCloseTheLink() {
        assertFalse(readyPeer().deliver(LabFrame.Error))
        val inbound = readyPeer()
        assertTrue(inbound.deliver(payload(1)))
        assertFalse(inbound.deliver(payload(1, FixtureKind.UNICODE)))
        assertEquals(1, received.size)
    }

    @Test
    fun limitsFixturesInEachTenSecondWindow() {
        val inbound = readyPeer()
        for (number in 1..24) {
            assertTrue(inbound.deliver(payload(number)))
            inbound.link.drain()
        }
        now = 9_999
        assertFalse(inbound.deliver(payload(25)))
        assertEquals(24, received.size)

        now = 0
        val next = readyPeer(UUID(3, 3))
        for (number in 1..24) {
            assertTrue(next.deliver(payload(number)))
            next.link.drain()
        }
        now = 10_000
        assertTrue(next.deliver(payload(25)))
    }

    @Test
    fun queuesAtMostEightAcknowledgments() {
        val inbound = readyPeer()
        for (number in 1..8) assertTrue(inbound.deliver(payload(number)))
        assertFalse(inbound.deliver(payload(9)))
        assertEquals(8, received.size)
        val acknowledged = inbound.link.drain().map {
            val complete = Assembly().push(it.copyOf().apply { this[5] = 1 }, 0) as AssemblyResult.Complete
            (LabWire.decode(complete.bytes) as LabFrame.Accepted).number
        }
        assertEquals((1..8).toList(), acknowledged)
    }

    @Test
    fun unansweredFixtureExpiresAtThirtySeconds() {
        val inbound = readyPeer()
        assertTrue(inbound.link.queue(LabFixture(1, FixtureKind.ASCII)))
        inbound.link.drain()
        now = 29_999
        assertFalse(inbound.link.expired())
        now = 30_000
        assertTrue(inbound.link.expired())
    }

    @Test
    fun onlyTheMatchingAcceptanceClearsTheWaitingFixtureOnce() {
        val inbound = readyPeer()
        assertTrue(inbound.link.queue(LabFixture(4, FixtureKind.ASCII)))
        inbound.link.drain()
        assertTrue(inbound.deliver(LabFrame.Accepted(5)))
        assertTrue(accepted.isEmpty())
        assertTrue(inbound.deliver(LabFrame.Accepted(4)))
        assertTrue(inbound.deliver(LabFrame.Accepted(4)))
        assertEquals(listOf(4), accepted)
        now = 60_000
        assertFalse(inbound.link.expired())
    }

    @Test
    fun stalledOutgoingChunkExpiresAtThirtySeconds() {
        val link = link(23)
        assertNotNull(link.nextPacket())
        now = 29_999
        assertFalse(link.expired())
        now = 30_000
        assertTrue(link.expired())
    }

    @Test
    fun partialInboundTransferExpiresAtThirtySeconds() {
        val link = link()
        val packets = Chunks.split(LabWire.encode(LabFrame.Hello(remote, 180)), 1, 20)
        assertTrue(link.receive(packets[0]))
        now = 29_999
        assertFalse(link.expired())
        now = 30_000
        assertTrue(link.expired())
        assertFalse(link.receive(packets[1]))
    }

    @Test
    fun replacementLinkToTheSamePeerDoesNotRedisplayAFixture() {
        assertTrue(readyPeer().deliver(payload(1)))
        val replacement = readyPeer()
        assertTrue(replacement.deliver(payload(1)))
        assertEquals(1, received.size)
        assertEquals(1, replacement.link.drain().size)

        assertTrue(readyPeer(UUID(3, 3)).deliver(payload(1)))
        assertEquals(2, received.size)
    }

    @Test
    fun replacementLinkStartsWithHelloAndDoesNotRetryAPendingFixture() {
        val first = readyPeer()
        assertTrue(first.link.queue(LabFixture(1, FixtureKind.MULTI_FRAGMENT)))
        val replacement = readyPeer()
        assertNull(replacement.link.nextPacket())
        assertTrue(replacement.link.queue(LabFixture(2, FixtureKind.ASCII)))
    }

    @Test
    fun bothEndsKeepTheSameConnectionWhicheverBecomesReadyFirst() {
        // Connection X was opened by `local`, connection Y by `remote`. Each end sees opposite roles.
        for ((self, other) in listOf(local to remote, remote to local)) {
            val x = if (self == local) LinkRole.CENTRAL else LinkRole.PERIPHERAL
            val y = if (self == local) LinkRole.PERIPHERAL else LinkRole.CENTRAL
            assertFalse(replacesExisting(y, x, self, other))
            assertTrue(replacesExisting(x, y, self, other))
        }
        for (role in LinkRole.entries) assertFalse(replacesExisting(role, role, local, remote))
    }

    @Test
    fun ledgerKeepsTheMostRecentlyUsed256Numbers() {
        fun accept(number: Int) = ledger.accept(remote, LabFixture(number, FixtureKind.ASCII))
        for (number in 1..256) assertEquals(FixtureLedger.Result.NEW, accept(number))
        assertEquals(FixtureLedger.Result.DUPLICATE, accept(1))
        assertEquals(FixtureLedger.Result.NEW, accept(257))
        assertEquals(FixtureLedger.Result.DUPLICATE, accept(1))
        assertEquals(FixtureLedger.Result.NEW, accept(2))
    }
}
