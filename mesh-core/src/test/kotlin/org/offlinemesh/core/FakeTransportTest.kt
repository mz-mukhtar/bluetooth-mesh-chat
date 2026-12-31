package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class FakeTransportTest {
    private class FakeTransport(val session: UUID) : Transport {
        var now = 0L
        val received = mutableListOf<LabFixture>()
        val accepted = mutableListOf<Int>()
        private val ledger = FixtureLedger()
        var link: LabLink? = null
        val peer = PeerHandle(1)

        override fun start() {
            link = LabLink(session, 23, ledger, { now }, { received.add(it) }, { number, _ -> accepted.add(number) })
        }

        override fun stop() {
            link = null
        }

        override fun send(peer: PeerHandle, fixture: LabFixture): Boolean =
            peer == this.peer && link?.queue(fixture) == true

        fun step(other: FakeTransport): Boolean {
            val sender = link ?: return false
            val recipient = other.link ?: return false
            val packet = sender.nextPacket() ?: return false
            assertNull(sender.nextPacket())
            assertTrue(recipient.receive(packet))
            sender.packetSent()
            return true
        }
    }

    private val a = FakeTransport(UUID(1, 1))
    private val b = FakeTransport(UUID(2, 2))

    private fun drain() {
        repeat(1000) {
            val progressedA = a.step(b)
            val progressedB = b.step(a)
            if (!progressedA && !progressedB) return
        }
        fail("Fake link never became idle")
    }

    @Test
    fun mutualHelloAndBidirectionalTransfersAtDefaultMtu() {
        a.start()
        b.start()
        val first = LabFixture(1, FixtureKind.MULTI_FRAGMENT)
        val second = LabFixture(2, FixtureKind.UNICODE)
        assertFalse(a.send(a.peer, first))
        drain()
        assertTrue(a.link!!.ready)
        assertTrue(b.link!!.ready)
        assertTrue(a.send(a.peer, first))
        assertFalse(a.send(a.peer, second))
        assertTrue(b.send(b.peer, second))
        assertTrue(a.step(b))
        assertTrue(a.accepted.isEmpty())
        drain()
        assertEquals(listOf(first), b.received)
        assertEquals(listOf(second), a.received)
        assertEquals(listOf(1), a.accepted)
        assertEquals(listOf(2), b.accepted)
        assertTrue(a.send(a.peer, first))
        drain()
        assertEquals(listOf(first), b.received)
        assertEquals(listOf(1, 1), a.accepted)
    }

    @Test
    fun stopAndReconnectDropIncompleteTransfer() {
        a.start()
        b.start()
        drain()
        val fixture = LabFixture(1, FixtureKind.MULTI_FRAGMENT)
        assertTrue(a.send(a.peer, fixture))
        assertTrue(a.step(b))
        a.now = 30_000
        b.now = 30_000
        assertTrue(a.link!!.expired())
        assertTrue(b.link!!.expired())
        a.stop()
        b.stop()
        assertFalse(a.send(a.peer, fixture))
        assertTrue(b.received.isEmpty())
        assertTrue(a.accepted.isEmpty())
        a.start()
        b.start()
        drain()
        assertTrue(a.send(a.peer, fixture))
        drain()
        assertEquals(listOf(fixture), b.received)
    }

    @Test
    fun acceptanceRequiresSubmittingTheLastFixtureChunk() {
        a.start()
        b.start()
        drain()
        val fixture = LabFixture(5, FixtureKind.MULTI_FRAGMENT)
        assertTrue(a.send(a.peer, fixture))
        assertTrue(a.step(b))
        val earlyAck = LabWire.encode(LabFrame.Accepted(fixture.number))
        for (packet in Chunks.split(earlyAck, 2, 20)) assertTrue(a.link!!.receive(packet))
        assertTrue(a.accepted.isEmpty())
        assertFalse(a.send(a.peer, fixture))
    }

    @Test
    fun duplicateLinkPreferenceAgreesAtBothEndsAndLedgerRejectsConflicts() {
        assertEquals(LinkRole.CENTRAL, preferredRole(a.session, b.session))
        assertEquals(LinkRole.PERIPHERAL, preferredRole(b.session, a.session))
        val ledger = FixtureLedger()
        val fixture = LabFixture(3, FixtureKind.ASCII)
        assertEquals(FixtureLedger.Result.NEW, ledger.accept(a.session, fixture))
        assertEquals(FixtureLedger.Result.DUPLICATE, ledger.accept(a.session, fixture))
        assertEquals(FixtureLedger.Result.CONFLICT, ledger.accept(a.session, fixture.copy(kind = FixtureKind.UNICODE)))
        assertEquals(FixtureLedger.Result.NEW, ledger.accept(b.session, fixture))
    }
}
