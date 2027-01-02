package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.Box
import org.offlinemesh.core.Limits
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Envelopes stay for replay protection until they expire. Finished ones must not block new traffic. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class CapacityTest {
    private fun exchange(sim: Sim, from: Int, to: Int, count: Int) {
        var next = 0
        sim.run(count * 30) {
            if (next < count && sim.arrived() == next && sim.send(from, to, "message $next")) next++
            next == count && sim.arrived() == count
        }
    }

    @Test fun aPhoneKeepsReceivingAfterMoreThan256MessagesInADay() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.connect(0, 1)
        exchange(sim, 0, 1, Limits.ROWS + 20)
        assertEquals(Limits.ROWS + 20, sim.arrived())
        assertEquals(0, sim.duplicates())
    }

    @Test fun aRelayKeepsForwardingAfterEarlierTrafficWasDelivered() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.line()
        exchange(sim, 0, 2, Limits.ROWS)
        assertEquals(Limits.ROWS, sim.arrived())
        assertTrue(sim.net[1].workspace.router.entries.count { it.box == Box.RELAY } > Limits.ROWS)
    }

    /** A receipt that went by relay is never confirmed to its sender, so it must not hold queue space. */
    @Test fun aPhoneKeepsReceivingThroughARelayAfterMoreThan256Messages() {
        val sim = Sim(3)
        sim.introduce(0, 2)
        sim.line()
        exchange(sim, 0, 2, Limits.ROWS + 20)
        assertEquals(Limits.ROWS + 20, sim.arrived())
        assertEquals(0, sim.duplicates())
    }

    /**
     * Two linked phones kept at the link's pace, one exchange per five seconds each way. Resending
     * messages whose receipts are still queued must not crowd out the receipts.
     */
    @Test fun sustainedTwoWayTrafficDoesNotCollapse() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.connect(0, 1)
        var next = 0
        sim.run(2_400) {
            if (next < 300 && sim.net.clock % 5_000 == 0L) {
                sim.send(next % 2, 1 - next % 2, "load $next")
                next++
                // A burst of five now and then, as several people typing at once would make.
                if (next % 50 == 0) repeat(5) { sim.send(it % 2, 1 - it % 2, "burst $next $it") }
            }
            next == 300 && sim.confirmed().size == sim.sent.size
        }
        assertEquals(sim.sent.size, sim.arrived())
        assertEquals(sim.sent.size, sim.confirmed().size)
        assertEquals(0, sim.duplicates())
    }
}
