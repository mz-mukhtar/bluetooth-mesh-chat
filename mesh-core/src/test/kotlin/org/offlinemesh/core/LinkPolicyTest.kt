package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.ServerAdmission.Decision
import java.util.UUID

class LinkPolicyTest {
    private var now = 0L

    @Test
    fun connectionsThatNeverSubscribeHoldNoSlotAndStayBounded() {
        val admission = ServerAdmission<Int>(maxLinks = 4, capacity = 8)
        for (device in 1..100) admission.connected(device)
        assertEquals(8, admission.observedCount)
        // Nothing was linked by those connections, so a real subscriber still gets in.
        assertEquals(Decision.Admit(23), admission.subscribe(101, linked = false, liveLinks = 0))
    }

    @Test
    fun subscriptionAdmitsWithTheMtuReportedEarlier() {
        val admission = ServerAdmission<String>(maxLinks = 4)
        admission.connected("peer")
        admission.mtuChanged("peer", 512)
        admission.connected("peer")
        assertEquals(Decision.Admit(512), admission.subscribe("peer", linked = false, liveLinks = 0))
        admission.mtuChanged("early", 185)
        admission.connected("early")
        assertEquals(Decision.Admit(185), admission.subscribe("early", linked = false, liveLinks = 1))
    }

    @Test
    fun repeatedSubscriptionAndFullTableCreateNoLink() {
        val admission = ServerAdmission<String>(maxLinks = 4)
        assertEquals(Decision.AlreadyLinked, admission.subscribe("peer", linked = true, liveLinks = 4))
        assertEquals(Decision.Full, admission.subscribe("other", linked = false, liveLinks = 4))
    }

    @Test
    fun disconnectForgetsTheMtu() {
        val admission = ServerAdmission<String>(maxLinks = 4)
        admission.mtuChanged("peer", 512)
        admission.disconnected("peer")
        assertEquals(Decision.Admit(23), admission.subscribe("peer", linked = false, liveLinks = 0))
    }

    private val session = UUID(2, 2)

    @Test
    fun aLinkedPeerIsNotRedialledUnderItsAdvertisingAddress() {
        val book = PeerAddressBook({ now })
        var dials = 0
        repeat(100) {
            now += 1_000
            if (!book.isAlreadyLinked("advertising", setOf(session))) {
                dials++
                // The HELLO on that dial identifies the peer, then the duplicate is closed.
                book.remember("advertising", session)
            }
        }
        assertEquals(1, dials)
    }

    @Test
    fun aLostPeerOrANewSessionCanBeDialledAgain() {
        val book = PeerAddressBook({ now })
        assertFalse(book.isAlreadyLinked("address", setOf(session)))
        book.remember("address", session)
        assertTrue(book.isAlreadyLinked("address", setOf(session)))
        assertFalse(book.isAlreadyLinked("address", emptySet()))
        assertFalse(book.isAlreadyLinked("address", setOf(UUID(3, 3))))
        book.remember("address", UUID(3, 3))
        assertTrue(book.isAlreadyLinked("address", setOf(UUID(3, 3))))
    }

    @Test
    fun mappingsExpireEvenIfSeenAgainAndAreBounded() {
        val book = PeerAddressBook({ now }, capacity = 4, ttlMs = 1_000)
        book.remember("address", session)
        now = 999
        book.remember("address", session)
        assertTrue(book.isAlreadyLinked("address", setOf(session)))
        now = 1_000
        assertFalse(book.isAlreadyLinked("address", setOf(session)))
        for (index in 1..20) book.remember("address $index", session)
        assertEquals(4, book.size)
        assertFalse(book.isAlreadyLinked("address 1", setOf(session)))
        book.clear()
        assertEquals(0, book.size)
    }
}
