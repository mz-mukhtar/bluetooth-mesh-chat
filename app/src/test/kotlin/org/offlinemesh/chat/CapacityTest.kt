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
}
