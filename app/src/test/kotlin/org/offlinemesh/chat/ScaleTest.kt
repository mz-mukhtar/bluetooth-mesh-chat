package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The documented size limits of groups, contacts and the network map. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class ScaleTest {
    /** Every pair can be linked, but no phone has more than four links at once, as on the radio. */
    private fun Phones.meetEveryone(rounds: Int) {
        val size = all.size
        repeat(rounds) { round ->
            // A ring whose step changes, so that over the rounds every pair meets.
            val step = 1 + round % (size / 2).coerceAtLeast(1)
            val edges = (0 until size).map { minOf(it, (it + step) % size) to maxOf(it, (it + step) % size) }
                .filter { it.first != it.second }.distinct()
            run(*edges.toTypedArray(), rounds = 12)
        }
    }

    @Test fun groupsOfTwoToEightDeliverToEveryMember() {
        for (size in listOf(2, 3, 5, Capacity.GROUP_MEMBERS)) {
            val net = Phones(*Array(size) { "m$it" })
            for (other in 1 until size) { net.scan(0, other); net.scan(other, 0) }
            val group = net[0].workspace.createGroup("Size $size", (1 until size).map { net[it].id })
            net.meetEveryone(size)
            for (other in 1 until size) net[other].workspace.acceptGroup(group)
            net.meetEveryone(size * 2)
            net[0].workspace.sendGroup(group, "from the owner")
            if (size > 1) net[1].workspace.sendGroup(group, "from a member at the same time")
            net.meetEveryone(size * 2)
            val mine = net[0].groups().single().messages.single { it.outgoing }
            assertEquals("size $size", "Delivered to all ${size - 1}", mine.status)
            for (member in 1 until size) {
                assertEquals("size $size member $member", 2, net[member].groups().single().messages.size)
            }
            net.all.forEach { it.db.close() }
        }
    }

    @Test fun twoContactsMayShareANameAndStaySeparate() {
        val net = Phones("A", "Sam", "Sam")
        net.scan(0, 1); net.scan(0, 2); net.scan(0, 1)
        val contacts = net[0].view().contacts
        assertEquals(listOf("Sam", "Sam"), contacts.map { it.display })
        assertNotEquals(contacts[0].id, contacts[1].id)
    }

    @Test fun theNetworkMapStaysBoundedAtItsLargest() {
        fun alias(n: Int) = Id(ByteArray(8) { if (it == 0) (n shr 8).toByte() else n.toByte() })
        val reporters = (0 until Topology.MAX_REPORTERS).map { r ->
            val peers = List(Topology.MAX_PEERS) { ReportedPeer(alias(1_000 + r * 8 + it), true) }
            Reporter(alias(r), TopologyReport(Id(ByteArray(32) { r.toByte() }), 1, 1, true, 4, peers), 0, null, false)
        }
        val links = List(4) { MeshLink(Id(ByteArray(32) { n -> (it + 1).toByte() }), true) }
        val graph = buildGraph(links, emptyList(), reporters, alias(9_999), 1_000)
        assertEquals(4 + Topology.MAX_REPORTERS * (1 + Topology.MAX_PEERS), graph.nodes.size)
        assertEquals(graph.nodes.size, graph.nodes.map { it.key }.toSet().size)
    }
}
