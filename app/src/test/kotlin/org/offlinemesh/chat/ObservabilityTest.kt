package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.*

class ObservabilityTest {
    private val sender = phone("A")
    private val relay = phone()
    private val recipient = phone("C")
    private var clock = 1_000L

    private fun traced(net: Network, vault: Vault, index: Int) =
        Traces(vault.records) { clock++ }.also { net.routers[index].observer = it }

    private fun network(): Network {
        sender.book.save(recipient.endpoint.self, "C")
        recipient.book.save(sender.endpoint.self, "A")
        return Network(listOf(sender.endpoint, relay.endpoint, recipient.endpoint))
    }

    @Test fun relayedMessageShowsEvidenceWithoutNamingAnUnknownPath() {
        val net = network()
        val a = traced(net, sender, 0)
        val b = traced(net, relay, 1)
        val c = traced(net, recipient, 2)
        val id = net.routers[0].enqueue(recipient.endpoint.identity, "hello".encodeToByteArray())
        net.run(0 to 1)
        val accepted = describeRoute(a.all()[id], true, false, "C")
        assertTrue(accepted.summary, accepted.summary.startsWith("Delivery not confirmed · a relay took it"))
        net.run(1 to 2)
        net.run(0 to 1)
        val sent = describeRoute(a.all()[id], true, true, "C")
        assertTrue(sent.summary, sent.summary.contains("Recipient receipt verified · a relay took it"))
        assertTrue(sent.summary, sent.summary.contains("2 reported link(s)"))
        assertEquals("This phone → link ${linkTag(relay.endpoint.identity)} → … → C", sent.path)
        val got = describeRoute(c.all()[id], false, false, "A")
        assertTrue(got.summary, got.summary.startsWith("Relayed · 2 links reported"))
        val carried = b.all().getValue(id)
        assertEquals(id.tag(), carried.reference)
        assertTrue(carried.events.any { it.step == Step.CARRIED })
        assertTrue(carried.events.any { it.step == Step.LINK_ACCEPTED })
        assertTrue(b.forwarded > 0)
        // The same reference appears on all three phones, and records survive a restart.
        val reopened = Traces(sender.records) { clock++ }
        assertEquals(a.all()[id], reopened.all()[id])
    }

    @Test fun directDeliveryAndMissingEvidence() {
        val net = network()
        val a = traced(net, sender, 0)
        val id = net.routers[0].enqueue(recipient.endpoint.identity, "hello".encodeToByteArray())
        net.run(0 to 2)
        val route = describeRoute(a.all()[id], true, true, "C")
        assertEquals("Recipient receipt verified · handed over one direct link", route.summary)
        assertEquals("This phone → C", route.path)
        assertEquals("This phone → ? → C", describeRoute(null, true, true, "C").path)
        assertEquals("C → ? → This phone", describeRoute(null, false, false, "C").path)
    }

    private fun id(n: Int) = Id(ByteArray(32) { n.toByte() })

    @Test fun graphKeepsObservedReportedAndStaleApart() {
        val me = Id(ByteArray(8) { 1 })
        fun reporter(n: Int, link: Id?, stale: Boolean, vararg peers: Id) = Reporter(
            Id(ByteArray(8) { n.toByte() }),
            TopologyReport(id(n), 1, 1, true, 2, peers.map { ReportedPeer(it, false) }), 0, link, stale,
        )
        val far = Id(ByteArray(8) { 9 })
        val graph = buildGraph(
            listOf(MeshLink(id(2), true, -60, true)), listOf(MeshLink(id(3), false)),
            listOf(reporter(2, id(2), false, far, me), reporter(4, null, true, far)), me, 5_000,
        )
        val observed = graph.nodes.single { it.evidence == Evidence.OBSERVED }
        assertEquals(1, observed.distance)
        assertTrue(observed.details.any { it.contains("-60 dBm") })
        assertTrue(observed.details.any { it.contains("2 non-sharing") })
        assertEquals(Evidence.STALE, graph.nodes.single { it.title == "Phone ${linkTag(id(3))}" }.evidence)
        assertEquals(3 + 1, graph.nodes.size)
        fun evidence(a: String, b: String) = graph.edges.single { setOf(it.from, it.to) == setOf(a, b) }.evidence
        assertEquals(Evidence.OBSERVED, evidence(SELF, observed.key))
        assertEquals(Evidence.REPORTED, evidence(observed.key, "alias:0909090909090909"))
        assertEquals(Evidence.STALE, evidence("alias:0404040404040404", "alias:0909090909090909"))
        assertEquals(2, graph.nodes.single { it.key == "alias:0909090909090909" }.distance)
    }

    @Test fun reportsAreSignedOptInAndCarryNoIdentity() {
        var on = false
        val a = TopologySharing { on }
        val b = TopologySharing { true }
        val link = id(7)
        val links = listOf(MeshLink(link, false))
        assertNull(a.due(links, false, 1_000_000, 0))
        on = true
        val report = a.due(links, false, 1_000_000, 0)!!
        assertNull("too soon", a.due(links, false, 1_000_000, 1_000))
        assertNotNull(b.receive(id(8), report, true, 1_000_000, 0))
        assertEquals(a.ownAlias, b.topology.aliasOf(id(8)))
        // The report holds a temporary key, not the neighbor's routing ID.
        assertFalse(report.joinToString(",").contains(link.bytes().joinToString(",")))
        assertNotEquals(a.ownAlias, TopologySharing { true }.ownAlias)
        val forged = report.copyOf().also { it[40] = (it[40] + 1).toByte() }
        assertNull(TopologySharing { true }.receive(id(8), forged, true, 1_000_000, 0))
        // A phone that does not share still sees reports but passes none on.
        val quiet = TopologySharing { false }
        assertNull(quiet.receive(id(8), report, true, 1_000_000, 0))
        assertEquals(1, quiet.topology.snapshot(0).size)
        // Nor does a sharing phone with relaying off.
        val unrelaying = TopologySharing { true }
        assertNull(unrelaying.receive(id(8), report, false, 1_000_000, 0))
        assertEquals(1, unrelaying.topology.snapshot(0).size)
    }
}
