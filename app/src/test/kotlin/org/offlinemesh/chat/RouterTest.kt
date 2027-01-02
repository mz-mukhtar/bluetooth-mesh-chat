package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.*
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.random.Random

internal class Disk : Journal {
    val bytes = mutableMapOf<Id, ByteArray>()
    var clock = 0L
    var fail = false
    override fun load() = clock to bytes.values.map(Entry::decode)
    override fun apply(now: Long, changes: List<Entry>, deletes: List<Id>) {
        check(!fail)
        clock = now
        deletes.forEach(bytes::remove)
        changes.forEach { bytes[it.id] = it.encode() }
    }
    override fun applyWithAdmission(now: Long, changes: List<Entry>, deletes: List<Id>, admission: Admission) {
        check(!fail)
        admission.persist()
        apply(now, changes, deletes)
    }
}

internal class LabNode(number: Int) : Endpoint {
    override val identity = Id(ByteArray(32) { number.toByte() })
    override val profile = Profile.MESH_LAB
    override fun pinned(destination: Id) = true
    override fun seal(header: Header, payload: ByteArray) = Envelope(header, Id(payload), Id(byteArrayOf()))
    override fun open(envelope: Envelope) = envelope.body.bytes().let { Opened(it, it) }
}

internal class Network(val nodes: List<Endpoint> = List(5, ::LabNode)) {
    var wall = 1_000_000L
    var sequence = 0L
    val disks = nodes.map { Disk() }
    fun restart(index: Int, relay: Boolean = true) = Router(nodes[index], disks[index], relay) {
        Id(ByteBuffer.allocate(16).putLong(0).putLong(++sequence).array())
    }.apply { tick(wall, wall) }
    val routers = nodes.indices.map { restart(it) }.toMutableList()
    val trace = mutableListOf<Pair<Int, Int>>()
    fun node(i: Int) = nodes[i].identity
    fun neighbor(i: Int) = Neighbor(node(i), UUID(0, i.toLong()), routers[i].relay)
    fun send(to: Int = 2, links: Int = 6) = routers[0].enqueue(node(to), "fixture-0001".encodeToByteArray(), links = links)
    fun advance(ms: Long) {
        wall += ms
        routers.forEach { it.tick(wall, wall) }
    }
    fun run(vararg edges: Pair<Int, Int>) {
        val links = edges.toList() + edges.map { it.second to it.first }
        repeat(200) {
            var busy = false
            for (i in nodes.indices) {
                val ready = links.filter { it.first == i }.map { neighbor(it.second) }
                val send = routers[i].next(ready) ?: continue
                busy = true
                var from = i
                var to = nodes.indexOfFirst { it.identity == send.to }
                var frame: MeshFrame? = send.frame
                var steps = 0
                while (frame != null) {
                    check(++steps <= 5)
                    if (frame is Transfer) trace.add(from to to)
                    val decoded = checkNotNull(MeshWire.decode(MeshWire.encode(frame)))
                    frame = routers[to].receive(node(from), decoded)
                    val old = from
                    from = to
                    to = old
                }
            }
            if (!busy) return
        }
        error("Network did not quiesce")
    }
}

class RouterTest {
    @Test fun inboundOffersHaveBoundedControlBudget() {
        val net = Network()
        val router = net.routers[1]
        val peer = net.node(0)
        val digest = Id(ByteArray(32) { 7 })
        repeat(12) { i ->
            assertTrue(router.receive(peer, Offer(Id(ByteArray(16) { i.toByte() }), digest, 1)) is Request)
        }
        assertNull(router.receive(peer, Offer(Id(ByteArray(16) { 20 }), digest, 1)))
        net.advance(1000)
        assertTrue(router.receive(peer, Offer(Id(ByteArray(16) { 21 }), digest, 1)) is Request)
    }
    private val net = Network()
    private val a = net.routers[0]
    private val b = net.routers[1]
    private val c = net.routers[2]
    private fun frame(hops: Int = 1, links: Int = 6): Transfer {
        net.send(links = links)
        return Transfer(a.entries.last().envelope!!, hops, 0)
    }

    @Test fun pausedDirectPeerStillHasPriority() {
        net.send()
        val peers = listOf(net.neighbor(1), net.neighbor(2))
        assertNull(a.next(peers, setOf(net.node(2))))
        assertEquals(net.node(2), a.next(peers)!!.to)
    }

    @Test fun unconfirmedDirectCommitAllowsFallbackAfterTimeout() {
        val f = frame()
        a.next(listOf(net.neighbor(2)))
        a.receive(net.node(2), Commit(f.envelope.header.id, f.envelope.digest))
        assertNull(a.next(listOf(net.neighbor(1))))
        assertFalse(a.entries.single().delivered)
        net.advance(30_001)
        net.run(0 to 1, 1 to 2)
        assertTrue(a.entries.first().delivered)
    }

    @Test fun boundedDistinctPeersReserveDirectSlot() {
        net.send()
        repeat(15) {
            val peer = Neighbor(LabNode(10 + it).identity, UUID(0, 1), true)
            assertTrue(a.next(listOf(peer))?.frame is Offer)
            a.disconnected(peer.node)
        }
        assertNull(a.next(listOf(net.neighbor(1))))
        assertTrue(a.next(listOf(net.neighbor(2)))?.frame is Transfer)
        assertEquals(16, a.entries.single().attempts.size)
    }

    @Test fun directBeforeRelay() {
        net.send()
        net.run(0 to 1, 1 to 2, 0 to 2)
        assertEquals(listOf(0 to 2, 2 to 0), net.trace)
        assertTrue(a.entries.first().delivered)
        assertTrue(b.entries.isEmpty())
    }

    @Test fun stalledDirectGivesRelayTheNextAttempt() {
        net.send()
        val peers = listOf(net.neighbor(1), net.neighbor(2))
        assertEquals(net.node(2), a.next(peers)!!.to)
        net.advance(Limits.TIMEOUT)
        assertEquals(net.node(1), a.next(peers)!!.to)
    }

    @Test fun interruptedDirectFallsBackAndLateDuplicateIsIdempotent() {
        net.send()
        val dropped = a.next(listOf(net.neighbor(2)))!!
        a.disconnected(dropped.to)
        net.run(0 to 1, 1 to 2)
        assertTrue(a.entries.first().delivered)
        assertTrue(c.receive(net.node(0), dropped.frame) is Commit)
        assertEquals(1, c.entries.count { it.box == Box.IN })
        assertEquals(1, c.entries.count { it.box == Box.OUT })
    }

    @Test fun delayedContactSurvivesJournalReopen() {
        net.send()
        net.run(0 to 1)
        assertFalse(a.entries.single().delivered)
        assertTrue(a.entries.single().attempts.values.single().accepted)
        net.advance(90_000)
        net.routers[1] = net.restart(1)
        net.run(1 to 2)
        assertEquals(2, c.entries.first().hops)
        assertFalse(a.entries.single().delivered)
        net.routers[1] = net.restart(1)
        net.run(1 to 0)
        assertTrue(a.entries.first().delivered)
    }

    @Test fun longerChainAndLastHop() {
        net.send(3, 3)
        net.run(0 to 1, 1 to 2, 2 to 3)
        assertEquals(3, net.routers[3].entries.first().hops)
        assertTrue(a.entries.first().delivered)
        assertTrue(b.receive(net.node(0), frame(2, 2)) is Reject)
    }

    @Test fun multipleRoutesAndCyclesTerminate() {
        net.send(4)
        net.run(0 to 1, 0 to 2, 1 to 2, 1 to 3, 2 to 3, 3 to 4)
        assertEquals(1, net.routers[4].entries.count { it.box == Box.IN })
        assertTrue(net.trace.size in 6..24)
        assertTrue(a.entries.first().delivered)
    }

    @Test fun disabledRelayAndPartitionExpire() {
        net.routers[1] = net.restart(1, false)
        net.send()
        net.run(0 to 1, 1 to 2)
        assertTrue(net.trace.isEmpty())
        net.advance(Limits.LIFE)
        assertEquals(Box.SEEN, net.restart(0).entries.single().box)
        net.advance(Limits.SKEW)
        assertTrue(net.restart(0).entries.isEmpty())
    }

    @Test fun clockRollbackAndPropagatedAge() {
        val f = frame()
        assertTrue(b.receive(net.node(0), f.copy(age = Limits.LIFE)) is Reject)
        net.wall -= 5000
        val rolledBack = net.restart(0)
        assertEquals(Box.SEEN, rolledBack.entries.single().box)
        assertFalse(rolledBack.clockReady)
        assertThrows(IllegalStateException::class.java) { rolledBack.enqueue(net.node(2), byteArrayOf(65)) }
        rolledBack.tick(net.wall + 5000, 10_000)
        assertTrue(rolledBack.clockReady)
        rolledBack.enqueue(net.node(2), byteArrayOf(65))
        assertEquals(Box.OUT, rolledBack.entries.last().box)
    }

    @Test fun improvedPathRetainsBudgetAndDeadline() {
        val f = frame(4)
        b.receive(net.node(0), f.copy(age = 5000))
        b.next(listOf(net.neighbor(2)))
        val row = b.entries.single()
        b.receive(net.node(3), f.copy(hops = 2))
        assertEquals(2, b.entries.single().hops)
        assertEquals(row.expires, b.entries.single().expires)
        assertEquals(row.attempts, b.entries.single().attempts)
        val changed = Envelope(f.envelope.header, Id(byteArrayOf(9)), f.envelope.signature)
        assertTrue(b.receive(net.node(0), f.copy(envelope = changed)) is Reject)
    }

    @Test fun failedCommitNeverAcknowledgesOrPartiallyPersists() {
        val f = frame()
        net.disks[2].fail = true
        assertThrows(IllegalStateException::class.java) { c.receive(net.node(0), f) }
        assertTrue(c.entries.isEmpty())
        assertTrue(net.restart(2).entries.isEmpty())
    }

    @Test fun retryBudgetsSurviveReconnect() {
        net.send()
        var sender = a
        repeat(8) { i ->
            val peer = net.neighbor(2).copy(session = UUID(0, (i / 3).toLong()))
            assertNotNull(sender.next(listOf(peer)))
            sender = net.restart(0)
            assertNull(sender.next(listOf(net.neighbor(2))))
            net.wall += 331_000
            sender.tick(net.wall, net.wall)
            // Direct retry is now permitted on a stable session after cooldown.
        }
        // The budget is spent, yet the destination is still tried slowly: it may save the sender later.
        val later = net.neighbor(2).copy(session = UUID(0, 9))
        assertNotNull(sender.next(listOf(later)))
        assertEquals(9, sender.entries.single().attempts.values.single().total)
        sender = net.restart(0)
        assertNull(sender.next(listOf(later.copy(session = UUID(0, 10)))))
    }

    @Test fun directRetryResumesOnTheSameSessionAfterCooldown() {
        net.send()
        val peer = net.neighbor(2)
        repeat(3) {
            assertNotNull(a.next(listOf(peer)))
            assertNull(a.next(listOf(peer)))
            net.advance(331_000)
        }
        // The recipient may have saved the sender without a BLE reconnect.
        assertNotNull(a.next(listOf(peer)))
        assertEquals(4, a.entries.single().attempts.getValue(peer.node).count)
        val restored = net.restart(0)
        assertNull(restored.next(listOf(peer)))
        net.wall += 331_000
        restored.tick(net.wall, net.wall)
        assertNotNull(restored.next(listOf(peer)))
        assertEquals(5, restored.entries.single().attempts.getValue(peer.node).total)
    }

    @Test fun stableDirectRetriesAreHourlyAfterEightAndExpire() {
        net.send()
        val peer = net.neighbor(2)
        repeat(Limits.TRIES) {
            assertNotNull(a.next(listOf(peer)))
            net.advance(331_000)
        }
        assertNotNull(a.next(listOf(peer)))
        net.advance(3_599_000)
        assertNull(a.next(listOf(peer)))
        net.advance(2_000)
        assertNotNull(a.next(listOf(peer)))
        net.advance(Limits.LIFE)
        assertNull(a.next(listOf(peer)))
    }

    @Test fun relayOffersStopWhenTheBudgetIsSpent() {
        net.send()
        var offers = 0
        repeat(20) { i ->
            if (a.next(listOf(Neighbor(net.node(1), UUID(5, i.toLong()), true))) != null) offers++
            a.disconnected(net.node(1))
            net.advance(331_000)
        }
        assertEquals(8, offers)
    }

    @Test fun saturatedRelayAndReplayLedgerRejectWithoutEviction() {
        repeat(Limits.ROWS) {
            assertTrue(b.receive(net.node(0), frame()) is Commit)
            net.advance(5000)
        }
        val first = b.entries.first()
        val overflow = Transfer(first.envelope!!.let {
            Envelope(it.header.copy(id = Id(ByteArray(16) { 42 })), it.body, it.signature)
        }, 1, 0)
        assertTrue(b.receive(net.node(0), overflow) is Reject)
        assertEquals(Limits.ROWS, b.entries.size)
        val tombstones = List(Limits.SEEN) {
            first.tombstone().copy(id = Id(ByteBuffer.allocate(16).putInt(it).array()))
        }
        val full = Disk().apply { apply(net.wall, tombstones, emptyList()) }
        val restored = Router(net.nodes[1], full, true).apply { tick(net.wall, 0) }
        assertTrue(restored.receive(net.node(0), overflow) is Reject)
        assertEquals(Limits.SEEN, restored.entries.size)
    }

    @Test fun clockCorrectionDuringSleepDoesNotCommitAndDiscardNewInbox() {
        val value = frame()
        c.tick(net.wall + 1000, net.wall + 20_000)
        assertFalse(c.clockReady)
        assertTrue(c.receive(net.node(0), value) is Reject)
        assertTrue(c.entries.isEmpty())
        c.tick(net.wall + 20_000, net.wall + 21_000)
        assertTrue(c.receive(net.node(0), value) is Commit)
        assertEquals(2, c.entries.size)
    }

    @Test fun monotonicResidenceExpiresWhileWallClockStalls() {
        val transfer = frame()
        b.receive(net.node(0), transfer.copy(age = Limits.LIFE - 500))
        b.tick(net.wall, net.wall + 501)
        assertEquals(Box.SEEN, b.entries.single().box)
        assertTrue(b.receive(net.node(0), transfer) is Reject)
    }

    @Test fun peerAndGlobalBucketsAndOutboxCap() {
        repeat(6) { assertTrue(b.receive(net.node(0), frame()) is Commit) }
        assertTrue(b.receive(net.node(0), frame()) is Reject)
        repeat(14) { assertTrue(b.receive(LabNode(it + 10).identity, frame()) is Commit) }
        assertTrue(b.receive(net.node(4), frame()) is Reject)
        net.advance(5000)
        assertTrue(b.receive(net.node(0), frame()) is Commit)
        repeat(256 - a.entries.size) { net.send() }
        assertThrows(IllegalStateException::class.java) { net.send() }
    }

    @Test fun malformedAndCanonicalWire() {
        val bytes = MeshWire.encode(frame())
        assertArrayEquals(byteArrayOf(1, 3) + ByteArray(16), MeshWire.encode(Request(Id(ByteArray(16)))))
        for (size in bytes.indices) assertNull(MeshWire.decode(bytes.copyOf(size)))
        assertNull(MeshWire.decode(bytes + 1.toByte()))
        val random = Random(20270101)
        repeat(4000) {
            val input = random.nextBytes(random.nextInt(2400))
            MeshWire.decode(input)?.let { assertArrayEquals(input, MeshWire.encode(it)) }
        }
    }
}
