package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.Limits
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class DeliveryStateTest {
    @Test fun aFullOutboxStillReceivesAndAcknowledges() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(1, 0); net.scan(0, 2)
        repeat(Limits.ROWS) { net[0].workspace.send(net[2].id, "waiting $it") }
        assertThrows(Refused::class.java) { net[0].workspace.send(net[2].id, "one too many") }

        net[1].workspace.send(net[0].id, "are you there")
        net.run(0 to 1, rounds = 4)
        assertTrue(net[0].view().messages.any { it.text == "are you there" })
        assertEquals("Delivered", net[1].view().messages.single { it.outgoing }.state)
    }

    @Test fun messagesToARemovedOrBlockedContactSayTheyAreNotSending() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(0, 2)
        net[0].workspace.send(net[1].id, "to B")
        net[0].workspace.send(net[2].id, "to C")
        net[0].workspace.remove(net[1].id)
        net[0].workspace.block(net[2].id)
        val view = net[0].view()
        assertEquals(listOf(PAUSED_NOTE, PAUSED_NOTE), view.messages.map { it.note })
        assertTrue(stoppedView(view).messages.all { it.note == PAUSED_NOTE })

        net.scan(0, 1)
        assertEquals(STOPPED_NOTE, stoppedView(net[0].view()).messages.single { it.text == "to B" }.note)
    }
}
