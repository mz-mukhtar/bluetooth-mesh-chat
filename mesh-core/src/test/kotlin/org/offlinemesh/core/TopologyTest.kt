package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test

class TopologyTest {
    private fun signature(key: ByteArray, data: ByteArray) = Id.digest(key + data).bytes().let { it + it }
    private fun store() = Topology { key, data, signed -> signature(key, data).contentEquals(signed) }
    private fun key(n: Int) = Id(ByteArray(32) { n.toByte() })
    private fun report(n: Int, sequence: Int, created: Long = 1_000_000, peers: List<ReportedPeer> = emptyList()) =
        Topology.encode(TopologyReport(key(n), sequence, created, true, 1, peers)) { signature(key(n).bytes(), it) }

    private val link = Id(ByteArray(32) { 99.toByte() })

    @Test fun acceptsSignedReportsAndForwardsThemOnce() {
        val store = store()
        val first = report(1, 1, peers = listOf(ReportedPeer(Id(ByteArray(8) { 5 }), false)))
        val forward = store.accept(link, null, first, 1_000_000, 0)!!.forward!!
        assertEquals(Topology.alias(key(1)), store.aliasOf(link))
        val reporter = store.snapshot(0).single()
        assertEquals(1, reporter.report.peers.size)
        assertFalse(reporter.stale)
        val other = store()
        // The forwarded copy still verifies, is not forwarded again and does not claim a direct link.
        assertNull(other.accept(link, null, forward, 1_000_000, 0)!!.forward)
        assertNull(other.aliasOf(link))
    }

    @Test fun rejectsTamperingReplayStaleClocksAndOwnEcho() {
        val store = store()
        val bytes = report(1, 5)
        for (i in 0 until bytes.size - 1) {
            val changed = bytes.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertNull("byte $i", store().accept(link, null, changed, 1_000_000, 0))
        }
        assertNull(store.accept(link, null, bytes, 1_000_000 + Limits.SKEW + 1, 0))
        assertNull(store.accept(link, Topology.alias(key(1)), bytes, 1_000_000, 0))
        assertNotNull(store.accept(link, null, bytes, 1_000_000, 0))
        assertNull(store.accept(link, null, bytes, 1_000_000, 60_000))
        assertNull(store.accept(link, null, report(1, 4), 1_000_000, 60_000))
        assertNull(store.accept(link, null, report(1, 6), 1_000_000, 10_000))
        assertNotNull(store.accept(link, null, report(1, 6), 1_000_000, 30_000))
        assertNull(store.accept(link, null, ByteArray(Topology.MAX_BYTES + 1), 1_000_000, 0))
        assertThrows(IllegalArgumentException::class.java) {
            report(1, 1, peers = List(5) { ReportedPeer(Id(ByteArray(8)), false) })
        }
    }

    @Test fun originalArrivingAfterAForwardedCopyStillIdentifiesTheLink() {
        val original = report(1, 1)
        val forwarded = original.copyOf().also { it[it.size - 1] = 0 }
        val store = store()
        assertNotNull(store.accept(link, null, forwarded, 1_000_000, 0))
        assertNull(store.aliasOf(link))
        val direct = Id(ByteArray(32) { 50 })
        assertNull(store.accept(direct, null, original, 1_000_000, 100)!!.forward)
        assertEquals(Topology.alias(key(1)), store.aliasOf(direct))
        assertNull(store.accept(link, null, original, 1_000_000, 200))
    }

    @Test fun boundsReportersRateAndAge() {
        val store = store()
        var now = 0L
        for (n in 1..Topology.MAX_REPORTERS) {
            now += 2_000
            assertNotNull("reporter $n", store.accept(link, null, report(n, 1), 1_000_000, now))
        }
        now += 2_000
        assertNull(store.accept(link, null, report(100, 1), 1_000_000, now))
        val burst = store()
        val accepted = (1..30).count { burst.accept(link, null, report(it, 1), 1_000_000, 0) != null }
        assertTrue("global burst $accepted", accepted <= 10)
        assertTrue(store.snapshot(now + Topology.FRESH).all { it.stale })
        assertTrue(store.snapshot(now + Topology.FORGET).isEmpty())
        assertNull(store.aliasOf(link))
    }

    @Test fun travelsInsideTheMeshFrame() {
        val bytes = report(1, 1)
        val decoded = MeshWire.decode(MeshWire.encode(MeshFrame.Report(bytes))) as MeshFrame.Report
        assertArrayEquals(bytes, decoded.bytes)
        assertNull(MeshWire.decode(MeshWire.encode(MeshFrame.Report(ByteArray(Topology.MAX_BYTES + 1)))))
    }
}
