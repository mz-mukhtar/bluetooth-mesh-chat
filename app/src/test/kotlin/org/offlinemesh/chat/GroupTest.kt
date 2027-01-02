package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class GroupTest {
    private val full = arrayOf(0 to 1, 0 to 2, 1 to 2)

    /** A owns the group. B and C know A but not each other. */
    private fun formed(vararg extra: String): Pair<Phones, Id> {
        val net = Phones("A", "B", "C", *extra)
        net.scan(0, 1); net.scan(0, 2); net.scan(1, 0); net.scan(2, 0)
        val group = net[0].workspace.createGroup("Dorm", listOf(net[1].id, net[2].id))
        net.run(*full)
        net[1].workspace.acceptGroup(group)
        net[2].workspace.acceptGroup(group)
        net.run(*full)
        return net to group
    }

    private fun Phones.group(phone: Int, id: Id) = this[phone].groups().single { it.group.id == id }
    private fun Phones.texts(phone: Int, id: Id) = group(phone, id).messages.map { it.text }
    private fun refused(action: () -> Unit) = assertThrows(Refused::class.java) { action() }

    @Test fun invitationNeedsAcceptanceAndThreeMembersConverse() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(0, 2); net.scan(1, 0); net.scan(2, 0)
        val id = net[0].workspace.createGroup("Dorm", listOf(net[1].id, net[2].id))
        net.run(*full)
        assertEquals(Membership.INVITED, net.group(1, id).group.status)
        assertEquals(1, net[1].view().unread["group/${stableItemKey(id)}"])
        refused { net[0].workspace.sendGroup(id, "too early") }
        refused { net[1].workspace.sendGroup(id, "not joined") }
        net[1].workspace.acceptGroup(id)
        net[2].workspace.acceptGroup(id)
        net.run(*full)
        assertTrue((0..2).all { phone -> net.group(phone, id).group.members.all { it.joined } })

        net[0].workspace.sendGroup(id, "from the owner")
        net.run(*full)
        assertEquals("Delivered to all 2", net.group(0, id).messages.single().status)
        net[1].workspace.sendGroup(id, "ሰላም from B")
        net.run(*full)
        assertEquals(listOf("from the owner", "ሰላም from B"), net.texts(2, id))
        assertEquals("Delivered to all 2", net.group(1, id).messages.last().status)
        // Group membership adds nobody to contacts and creates no private conversation or request.
        assertEquals(1, net[1].view().contacts.size)
        assertTrue(net[1].view().unsaved.isEmpty())
        assertTrue(net[1].view().messages.isEmpty())
    }

    @Test fun relayCarriesGroupContentItCannotRead() {
        val net = Phones("A", "B", "C")
        net.scan(0, 2); net.scan(2, 0)
        val id = net[0].workspace.createGroup("Secret plans", listOf(net[2].id))
        net.run(0 to 1, 1 to 2)
        net[2].workspace.acceptGroup(id)
        net.run(0 to 1, 1 to 2)
        net[0].workspace.sendGroup(id, "the secret words")
        net.run(0 to 1, 1 to 2)
        assertEquals(listOf("the secret words"), net.texts(2, id))
        assertEquals("Delivered to all 1", net.group(0, id).messages.single().status)
        assertTrue(net.trace.none { it == 0 to 2 || it == 2 to 0 })
        val relay = net[1]
        assertTrue(relay.groups().isEmpty())
        assertTrue(relay.view().messages.isEmpty())
        assertTrue(relay.view().unread.isEmpty())
        for (entry in relay.workspace.router.entries.mapNotNull { it.envelope }) {
            assertNull(relay.workspace.vault.endpoint.open(entry))
            val wire = entry.encode().decodeToString()
            assertFalse(wire.contains("secret words") || wire.contains("Secret plans"))
        }
    }

    @Test fun partialDeliverySurvivesRestartAndCompletesLater() {
        val (net, id) = formed()
        net[0].workspace.sendGroup(id, "who is here")
        net.run(0 to 1)
        assertEquals("Delivered to 1 of 2 · 1 pending", net.group(0, id).messages.single().status)
        net[0].restart()
        assertEquals("Delivered to 1 of 2 · 1 pending", net.group(0, id).messages.single().status)
        assertEquals(1, net.group(0, id).messages.size)
        net.later(3_700_000)
        net.run(0 to 2)
        assertEquals("Delivered to all 2", net.group(0, id).messages.single().status)
        // The record outlives the envelopes, which are forgotten after their lifetime.
        net.later(Limits.LIFE + Limits.SKEW)
        net[0].workspace.tick()
        assertEquals("Delivered to all 2", net.group(0, id).messages.single().status)
    }

    @Test fun repeatedDeliveryShowsOneMessage() {
        val (net, id) = formed()
        net[0].workspace.sendGroup(id, "once")
        net.run(*full)
        val copies = net.transfers.filter { it.first == 1 && it.second.envelope.header.kind == Kind.TEXT }
        for ((_, frame) in copies) net[1].workspace.router.receive(net[0].id, frame)
        assertEquals(listOf("once"), net.texts(1, id))
    }

    @Test fun removedMemberIsToldAndNoLongerAccepted() {
        val (net, id) = formed()
        net[0].workspace.removeMember(id, net[2].id)
        net.run(*full)
        assertEquals(Membership.REMOVED, net.group(2, id).group.status)
        assertEquals(2, net.group(1, id).group.members.size)
        refused { net[2].workspace.sendGroup(id, "still here?") }
        net[1].workspace.sendGroup(id, "after removal")
        net.run(*full)
        assertEquals("Delivered to all 1", net.group(1, id).messages.single().status)
        assertTrue(net.texts(2, id).isEmpty())
        assertNull(net[1].workspace.vault.groups.peer(net[2].id))
        // Even a forged message with the right group ID is refused.
        val forged = GroupContent.Message(id, 1, Id.fresh(), net.clock, "forged")
        assertFalse(net[1].workspace.vault.groups.permits(
            net[2].workspace.vault.endpoint.self, false, forged.encode()))
    }

    @Test fun removalCancelsCopiesStillWaitingOnOtherPhones() {
        val (net, id) = formed()
        net[1].workspace.sendGroup(id, "C is away")
        net.run(0 to 1)
        net[0].workspace.removeMember(id, net[2].id)
        net.run(0 to 1)
        val message = net.group(1, id).messages.single()
        assertEquals("Cancelled", message.copies.single { it.to == net[2].id }.state)
        // B may still relay other people's envelopes to C, such as the owner's removal notice.
        assertFalse(net[1].workspace.router.entries.any {
            it.box == Box.OUT && it.pending && it.envelope!!.header.destination == net[2].id
        })
    }

    @Test fun onlyTheOwnerCanChangeMembershipAndOldRevisionsAreIgnored() {
        val (net, id) = formed("D")
        val book = net[1].workspace.vault.groups
        val owner = net[0].workspace.vault.endpoint.self
        val current = book[id]!!
        val stranger = net[3].workspace.vault.endpoint.self
        fun roster(revision: Int, members: List<Member>, name: String = "Taken over") =
            GroupContent.Roster(id, revision, false, name, members).encode()
        val grown = current.members + Member(stranger, "D", true)
        // C is a member but not the owner. D is nobody.
        assertFalse(book.permits(net[2].workspace.vault.endpoint.self, true,
            roster(current.revision + 5, grown)))
        assertFalse(book.permits(stranger, true, roster(current.revision + 5, grown)))
        assertTrue(book.permits(owner, true, roster(current.revision, grown)))
        assertNull("same revision", book.admission(owner, roster(current.revision, grown), "A"))
        assertNull("older revision", book.admission(owner, roster(current.revision - 1, grown), "A"))
        assertFalse(book.permits(stranger, true, GroupContent.Message(id, 1, Id.fresh(), 1, "x").encode()))
        assertFalse(book.permits(owner, true, byteArrayOf(9, 9, 9)))
        // Out of order: the newer list wins whichever arrives first.
        checkNotNull(book.admission(owner, roster(current.revision + 2, grown, "Newer"), "A"))
            .admission.let { it.persist(); it.committed() }
        assertNull(book.admission(owner, roster(current.revision + 1, current.members, "Older"), "A"))
        assertEquals("Newer", book[id]!!.name)
        assertEquals(Membership.JOINED, book[id]!!.status)
        refused { net[1].workspace.removeMember(id, net[2].id) }
        refused { net[1].workspace.renameGroup(id, "Mine") }
    }

    @Test fun invitationsFromUnsavedPeopleAreRefused() {
        val net = Phones("A", "B")
        net.scan(0, 1)
        val id = net[0].workspace.createGroup("Unwanted", listOf(net[1].id))
        net.run(0 to 1)
        assertTrue(net[1].groups().isEmpty())
        assertTrue(net[1].view().unsaved.isEmpty())
        // Saving the inviter lets the retried invitation through.
        net.scan(1, 0)
        net.later(3_700_000)
        net.run(0 to 1)
        assertEquals(id, net[1].groups().single().group.id)
    }

    @Test fun declineLeaveCloseAndDelete() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(0, 2); net.scan(1, 0); net.scan(2, 0)
        val id = net[0].workspace.createGroup("Dorm", listOf(net[1].id, net[2].id))
        net.run(*full)
        net[1].workspace.leaveGroup(id) // decline
        net[2].workspace.acceptGroup(id)
        net.run(*full)
        assertEquals(listOf(net[0].id, net[2].id), net.group(0, id).group.members.map { it.id })
        assertEquals(Membership.LEFT, net.group(1, id).group.status)
        net[2].workspace.sendGroup(id, "before leaving")
        net.run(*full)
        net[2].workspace.leaveGroup(id)
        net.run(*full)
        assertEquals(1, net.group(0, id).group.members.size)
        assertEquals(listOf("before leaving"), net.texts(2, id))
        // A new invitation needs a new acceptance.
        net[0].workspace.addMember(id, net[2].id)
        net.run(*full)
        assertEquals(Membership.INVITED, net.group(2, id).group.status)
        refused { net[0].workspace.leaveGroup(id) }
        refused { net[0].workspace.deleteGroup(id) }
        net[0].workspace.closeGroup(id)
        net.run(*full)
        assertEquals(Membership.REMOVED, net.group(2, id).group.status)
        net[2].workspace.deleteGroup(id)
        net[0].workspace.deleteGroup(id)
        assertTrue(net[0].groups().isEmpty() && net[2].groups().isEmpty())
    }

    @Test fun capacityAndQueuePressureNeverStoreAPartialFanOut() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(0, 2); net.scan(1, 0); net.scan(2, 0)
        val others = List(Capacity.GROUP_MEMBERS) { endpointOnly().self }
        others.forEach { net[0].workspace.vault.book.save(it, null) }
        refused { net[0].workspace.createGroup("Too many", others.map { it.id }) }
        val id = net[0].workspace.createGroup("Fits", listOf(net[1].id, net[2].id) + others.take(5).map { it.id })
        assertEquals(Capacity.GROUP_MEMBERS, net.group(0, id).group.members.size)
        refused { net[0].workspace.addMember(id, others[6].id) }
        net.run(*full)
        net[1].workspace.acceptGroup(id)
        net[2].workspace.acceptGroup(id)
        net.run(*full)
        net.later(Limits.LIFE + Limits.SKEW)
        net[0].workspace.tick()
        var sent = 0
        while (net[0].workspace.router.room(2)) { net[0].workspace.sendGroup(id, "fill $sent"); sent++ }
        val queued = net[0].workspace.router.entries.size
        refused { net[0].workspace.sendGroup(id, "does not fit") }
        assertEquals(queued, net[0].workspace.router.entries.size)
        assertEquals(sent, net.group(0, id).messages.size)
    }

    @Test fun largestRosterStillFitsOneEnvelope() {
        val name = "ሰ".repeat(40)
        val members = List(GroupContent.WIRE_MEMBERS) {
            Member(endpointOnly().self, GroupContent.rosterName(name), true)
        }
        val roster = GroupContent.Roster(Id.fresh(), 1, false, "ሰ".repeat(40), members)
        val bytes = roster.encode()
        assertTrue("${bytes.size}", bytes.size <= Limits.STRUCTURED)
        assertEquals(members.map { it.id }, (GroupContent.parse(bytes) as GroupContent.Roster).members.map { it.id })
        assertNull(GroupContent.parse(bytes + 0))
        assertNull(GroupContent.parse(bytes.copyOf(bytes.size - 1)))
        val random = kotlin.random.Random(7)
        repeat(2000) { GroupContent.parse(random.nextBytes(random.nextInt(2000))) }
    }
}
