package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.Box
import org.offlinemesh.core.Limits
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class RoutingScenarioTest {
    private fun Sim.deliver(from: Int, to: Int, text: String, seconds: Int = 600): Boolean {
        assertTrue(send(from, to, text))
        run(seconds) { confirmed().any { it.text == text } }
        return sent.getValue(text).arrived != null
    }

    private fun Sim.relayed(node: Int) = net[node].workspace.router.entries.count { it.box == Box.RELAY }

    private fun Sim.assertExactlyOnce() {
        assertEquals(0, duplicates())
        assertEquals(0, falselyConfirmed())
    }

    @Test fun aDirectLinkIsPreferredOverARelay() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.ring()
        assertTrue(sim.deliver(0, 2, "direct"))
        assertEquals(0, sim.relayed(1))
        sim.assertExactlyOnce()
    }

    @Test fun aRelayIsNeededWorksBothWaysAndStopsWhenRemoved() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.line()
        assertTrue(sim.deliver(0, 2, "through B"))
        assertTrue(sim.deliver(2, 0, "and back"))
        sim.isolate(1)
        assertFalse(sim.deliver(0, 2, "while B is gone", 300))
        sim.line()
        sim.run(600) { sim.confirmed().size == 3 }
        assertEquals(3, sim.confirmed().size)
        sim.assertExactlyOnce()
    }

    @Test fun aRelayWithRelayingOffCarriesNothing() {
        val sim = Sim(3, relayOff = setOf(1))
        sim.introduce(0, 2)
        sim.line()
        assertFalse(sim.deliver(0, 2, "not carried", 900))
        assertEquals(0, sim.relayed(1))
        assertTrue(sim.confirmed().isEmpty())
    }

    @Test fun storedMessagesCrossAPartitionThatNeverFullyConnects() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.connect(0, 1)
        sim.send(0, 2, "carried")
        sim.run(60)
        sim.disconnect(0, 1)
        sim.run(3_600)
        sim.connect(1, 2)
        sim.run(600) { sim.arrived() == 1 }
        assertEquals(1, sim.arrived())
        assertTrue(sim.confirmed().isEmpty())
        sim.disconnect(1, 2)
        sim.connect(0, 1)
        sim.run(900) { sim.confirmed().size == 1 }
        assertEquals(1, sim.confirmed().size)
        sim.assertExactlyOnce()
    }

    @Test fun anotherRouteIsUsedWhenOneBreaks() {
        val sim = Sim(6)
        sim.introduce(0, 3)
        sim.ring()
        assertTrue(sim.deliver(0, 3, "first"))
        sim.disconnect(1, 2)
        assertTrue(sim.deliver(0, 3, "other way"))
        sim.assertExactlyOnce()
    }

    @Test fun sixLinksIsTheLimit() {
        val within = Sim(Limits.LINKS + 1)
        within.introduce(0, Limits.LINKS)
        within.line()
        assertTrue(within.deliver(0, Limits.LINKS, "six links", 900))
        val beyond = Sim(Limits.LINKS + 2)
        beyond.introduce(0, Limits.LINKS + 1)
        beyond.line()
        assertFalse(beyond.deliver(0, Limits.LINKS + 1, "seven links", 1_800))
    }

    @Test fun trafficStopsInACyclicNetwork() {
        val sim = Sim(8)
        sim.introduce(0, 4)
        sim.ring()
        sim.connect(1, 5)
        sim.connect(3, 7)
        assertTrue(sim.deliver(0, 4, "once"))
        sim.run(3_600)
        val settled = sim.frames
        sim.run(1_800)
        assertEquals(settled, sim.frames)
        sim.assertExactlyOnce()
    }

    @Test fun queuedMessagesSurviveRestartsOfSenderAndRelay() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.send(0, 2, "queued before restart")
        sim.restart(0)
        sim.connect(0, 1)
        sim.run(60)
        sim.disconnect(0, 1)
        sim.restart(1)
        sim.connect(1, 2)
        sim.run(600) { sim.arrived() == 1 }
        assertEquals(1, sim.arrived())
        sim.restart(2)
        sim.connect(0, 1)
        sim.run(900) { sim.confirmed().size == 1 }
        assertEquals(1, sim.confirmed().size)
        sim.assertExactlyOnce()
    }

    @Test fun offlineHistoryClearingKeepsTheClockRollbackMark() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.send(0, 1, "before")
        // A restarted phone has not ticked its router, as during edits made with the mesh stopped.
        sim.net[0].restart()
        sim.net[0].workspace.clearHistory()
        sim.net[0].restart()
        sim.net.clock -= 3_600_000
        sim.net[0].workspace.tick()
        assertFalse(sim.net[0].workspace.router.clockReady)
    }

    @Test fun anExpiredMessageIsNeverDelivered() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.send(0, 1, "too late")
        sim.net.later(Limits.LIFE + 1_000)
        sim.connect(0, 1)
        sim.run(600)
        assertEquals(0, sim.arrived())
        assertTrue(sim.confirmed().isEmpty())
    }

    /**
     * Relay offers stop after three per connection (D36), so a link that keeps losing frames without
     * dropping can strand a message until the next connection.
     */
    @Test fun lossyLinksNeverCauseDuplicatesOrFalseReceipts() {
        val sim = Sim(5, seed = 7)
        for (node in 1..4) sim.introduce(0, node)
        sim.line()
        sim.loss = 0.3
        for (node in 1..4) repeat(5) { sim.send(0, node, "to $node number $it") }
        sim.run(7_200) { sim.confirmed().size == 20 }
        sim.assertExactlyOnce()
        repeat(3) {
            for (node in 0..3) {
                sim.disconnect(node, node + 1)
                sim.connect(node, node + 1)
            }
            sim.run(1_800)
        }
        sim.assertExactlyOnce()
        assertTrue("only ${sim.arrived()} of 20 arrived", sim.arrived() >= 18)
    }
}
