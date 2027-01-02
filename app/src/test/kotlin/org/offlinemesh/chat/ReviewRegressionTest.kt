package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.Commit
import org.offlinemesh.core.MeshFrame.Offer
import org.offlinemesh.core.MeshFrame.PublicItem
import org.offlinemesh.core.MeshFrame.PublicOffer
import org.offlinemesh.core.MeshFrame.Transfer
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** Defects found by the independent review of 0.6.0-alpha. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class ReviewRegressionTest {
    private fun id(seed: Int, size: Int = 32) = Id(ByteArray(size) { seed.toByte() })

    /** An envelope that only looks like one: relays cannot check who wrote it or for whom. */
    private fun junk(net: Phones, number: Int) = Envelope(
        Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { if (it < 4) (number shr (8 * it)).toByte() else 9 }),
            id(1), id(2), net.clock),
        Id(ByteArray(40) { 3 }), Id(ByteArray(64) { 4 }),
    )

    private fun neighbor(phone: Phones.Phone, session: Long = 1) = Neighbor(phone.id, UUID(9, session), true)

    @Test fun nearlyExpiredRelayTrafficDoesNotStayInTheLedger() {
        val net = Phones("R")
        val router = net[0].workspace.router
        net[0].workspace.tick()
        repeat(50) {
            net.later(5_000)
            net[0].workspace.tick()
            val envelope = junk(net, it)
            assertTrue(router.receive(id(7), Transfer(envelope, 1, Limits.LIFE - 1)) is Commit)
        }
        net.later(Limits.SKEW + 5_000)
        net[0].workspace.tick()
        net[0].workspace.tick()
        assertEquals(0, router.entries.size)
    }

    @Test fun ownMessagesAreOfferedToRelaysBeforeCarriedOnes() {
        val net = Phones("A", "B", "C")
        net.scan(0, 2)
        val router = net[0].workspace.router
        net[0].workspace.tick()
        router.receive(id(7), Transfer(junk(net, 1), 1, 0))
        val own = net[0].workspace.send(net[2].id, "mine")
        val offer = router.next(listOf(neighbor(net[1])))!!.frame as Offer
        assertEquals(own, offer.id)
    }

    @Test fun aFalseAcceptanceDoesNotStopDirectDelivery() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.send(0, 1, "for the real one")
        val router = sim.net[0].workspace.router
        // Someone else claims to be the recipient, takes the message and says it was accepted.
        val taken = router.next(listOf(neighbor(sim.net[1])))!!.frame as Transfer
        router.receive(sim.net[1].id, Commit(taken.envelope.header.id, taken.envelope.digest))
        sim.net.later(60_000)
        sim.connect(0, 1)
        sim.run(900) { sim.confirmed().size == 1 }
        assertEquals(1, sim.arrived())
        assertEquals(1, sim.confirmed().size)
    }

    @Test fun aFalselyAcceptedReceiptIsSentAgainWhenTheMessageReturns() {
        val sim = Sim(2)
        sim.introduce(0, 1)
        sim.send(0, 1, "received")
        sim.connect(0, 1)
        val a = sim.net[0].workspace.router
        val b = sim.net[1].workspace.router
        // The message crosses, but the link drops before the receipt leaves.
        sim.net.later(1_000)
        sim.net.all.forEach { it.workspace.tick() }
        val text = a.next(listOf(neighbor(sim.net[1])))!!.frame
        val accepted = b.receive(sim.net[0].id, text)!!
        a.receive(sim.net[1].id, accepted)
        sim.disconnect(0, 1)
        // Someone else claims to be the sender and swallows the receipt.
        val receipt = b.next(listOf(neighbor(sim.net[0])))!!.frame as Transfer
        b.receive(sim.net[0].id, Commit(receipt.envelope.header.id, receipt.envelope.digest))
        sim.net.later(60_000)
        sim.connect(0, 1)
        sim.run(900) { sim.confirmed().size == 1 }
        assertEquals(1, sim.confirmed().size)
        assertEquals(0, sim.duplicates())
    }

    @Test fun aGroupMemberWithoutAnIntroductionCannotStopTheMesh() {
        // 0 is the victim, 1 its contact, 2 a key only the group introduces, 3..10 strangers.
        val net = Phones(*Array(11) { "p$it" })
        net.scan(0, 1); net.scan(1, 0); net.scan(1, 2)
        net[1].workspace.createGroup("Lure", listOf(net[0].id, net[2].id))
        net.run(0 to 1)
        for (stranger in 3..10) {
            net.scan(stranger, 0)
            net[stranger].workspace.send(net[0].id, "request $stranger")
            net.run(0 to stranger)
        }
        assertEquals(8, net[0].view().unsaved.size)
        val attacker = net[2].workspace.vault.endpoint
        val victim = net[0].workspace.vault.endpoint
        val header = Header(Profile.SECURE, Kind.TEXT, Id.fresh(), attacker.identity, victim.identity, net.clock)
        val body = victim.self.encrypt.encrypt(byteArrayOf(0) + "hi".encodeToByteArray(), Suite.context(header))
        val envelope = Envelope(header, Id(body), Id(attacker.signPublic(Suite.signed(header, body))))
        net[0].workspace.router.receive(attacker.identity, Transfer(envelope, 1, 0))
        assertEquals(8, net[0].view().unsaved.size)
    }

    private fun Phones.publicRound(from: Int, to: Int) {
        val offer = this[from].workspace.publicOffer(this[to].id) ?: return
        val request = this[to].workspace.receivePublic(this[from].id, offer) ?: return
        val item = this[from].workspace.receivePublic(this[to].id, request) ?: return
        this[to].workspace.receivePublic(this[from].id, item)
    }

    private fun Phones.code(phone: Int, channel: Id) =
        PublicContent.code(checkNotNull(this[phone].workspace.bulletin[channel]).bytes)

    private fun Phones.posts(phone: Int) = this[phone].view().channels.single().posts

    private fun Phones.inject(to: Int, bytes: ByteArray, channel: Id, link: Int = 99) {
        val from = id(link)
        val target = this[to].workspace
        val itemId = Id(Id.digest(bytes).bytes().copyOf(16))
        target.receivePublic(from, PublicOffer(itemId, channel))?.let { target.receivePublic(from, PublicItem(1, bytes)) }
    }

    private fun Phones.signedPost(author: Int, channel: Id, text: String): ByteArray {
        val endpoint = this[author].workspace.vault.endpoint
        return PublicContent.encode(PublicContent.Post(channel, endpoint.self, clock, PublicContent.POST_LIFE,
            this[author].name, text), endpoint::signPublic)
    }

    @Test fun postsHeldBackByTheRateLimitArriveLater() {
        val net = Phones("A", "B")
        val channel = net[0].workspace.createChannel("Campus", "", true)
        net[1].workspace.joinChannel(net.code(0, channel))
        repeat(20) { net.later(1); net[0].workspace.post(channel, "post $it") }
        repeat(400) { net.later(5_000); net.publicRound(0, 1) }
        assertEquals(20, net.posts(1).size)
    }

    @Test fun invalidPublicItemsDoNotUseUpTheSharedAllowance() {
        val net = Phones("A", "B")
        val channel = net[0].workspace.createChannel("Campus", "", false)
        net[1].workspace.joinChannel(net.code(0, channel))
        repeat(12) { net.inject(1, ByteArray(200) { _ -> it.toByte() }, channel, link = 98) }
        net.inject(1, net.signedPost(0, channel, "genuine"), channel)
        assertEquals(listOf("genuine"), net.posts(1).map { it.text })
    }

    @Test fun theCurrentPublisherListIsStillOfferedAfterADay() {
        val net = Phones("A", "B")
        net.scan(0, 1)
        val channel = net[0].workspace.createChannel("Campus", "", true)
        net[1].workspace.joinChannel(net.code(0, channel))
        net[0].workspace.setPublisher(channel, net[1].id, true)
        net.later(Limits.LIFE * 2)
        net[0].workspace.bulletin.expire(net.clock)
        net.publicRound(0, 1)
        assertEquals(listOf(net[1].id), net[1].workspace.bulletin[channel]!!.descriptor.publishers)
    }

    @Test fun strangersCannotPushOutPostsFromContactsOrMyself() {
        val net = Phones("A", "B", "S")
        net.scan(0, 1)
        val channel = net[0].workspace.createChannel("Campus", "", false)
        net[0].workspace.post(channel, "mine")
        net.later(1_000)
        net.inject(0, net.signedPost(1, channel, "from a contact"), channel)
        repeat(Capacity.POSTS + 10) {
            net.later(10_000)
            net.inject(0, net.signedPost(2, channel, "flood $it"), channel)
        }
        val texts = net.posts(0).map { it.text }
        assertEquals(Capacity.POSTS, texts.size)
        assertTrue("mine" in texts && "from a contact" in texts)
    }

    @Test fun aReusedGroupMessageIdStillGivesEveryRowItsOwnKey() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1); net.scan(0, 2); net.scan(1, 0); net.scan(2, 0)
        val group = net[0].workspace.createGroup("Dorm", listOf(net[1].id, net[2].id))
        net.run(0 to 1, 0 to 2, 1 to 2)
        net[1].workspace.acceptGroup(group)
        net[2].workspace.acceptGroup(group)
        net.run(0 to 1, 0 to 2, 1 to 2)
        val first = net[1].workspace.sendGroup(group, "the original")
        net.run(0 to 1, 0 to 2, 1 to 2)
        // C sends its own message under the ID B used.
        val copy = GroupContent.Message(group, net[2].groups().single().group.revision, first, net.clock, "reused")
        net[2].workspace.router.enqueueControl(net[0].id, copy.encode())
        net.run(0 to 1, 0 to 2, 1 to 2)
        val messages = net[0].groups().single().messages
        assertEquals(2, messages.count { it.id == first })
        assertEquals(messages.size, messages.map { it.key }.toSet().size)
    }

    @Test fun strangersAreMarkedAndMutedEntriesDoNotCountTowardsAlerts() {
        val net = Phones("A", "B")
        net.scan(1, 0)
        val alerts = mutableListOf<Arrival>()
        net[0].workspace.vault.inbox.onArrival = { alerts.add(it) }
        net[1].workspace.renameSelf("Your Bank")
        net[1].workspace.send(net[0].id, "hello")
        net.run(0 to 1)
        assertEquals("Message request · Your Bank (unverified)", alerts.single().title)

        val channel = net[0].workspace.createChannel("Campus", "", false)
        net[1].workspace.joinChannel(net.code(0, channel))
        net[1].workspace.post(channel, "muted post")
        repeat(3) { net.later(5_000); net.publicRound(1, 0) }
        val inbox = net[0].workspace.vault.inbox
        assertEquals("Your Bank (unverified): muted post", alerts.last().text)
        assertEquals(0, inbox.count(Category.PUBLIC))
        assertEquals(1, inbox.counts()[alerts.last().conversation])
        net[0].restart()
        assertEquals(0, net[0].workspace.vault.inbox.count(Category.PUBLIC))
    }

    @Test fun aStoppedMeshShowsNoGroupCopyAsSending() {
        val net = Phones("A", "B")
        net.scan(0, 1); net.scan(1, 0)
        val group = net[0].workspace.createGroup("Dorm", listOf(net[1].id))
        net.run(0 to 1)
        net[1].workspace.acceptGroup(group)
        net.run(0 to 1)
        net[0].workspace.sendGroup(group, "on the way")
        net[0].workspace.router.next(listOf(neighbor(net[1])))
        val live = net[0].workspace.view(setOf(net[1].id), net[0].workspace.router.activeTransfers)
        assertEquals("Sending to 1", live.groups.single().messages.single().status)
        assertEquals("Queued for 1", stoppedView(live).groups.single().messages.single().status)
    }

    @Test fun anAnswerFromBeforeRemovalDoesNotRejoinAMember() {
        val net = Phones("A", "B")
        net.scan(0, 1); net.scan(1, 0)
        val group = net[0].workspace.createGroup("Dorm", listOf(net[1].id))
        net.run(0 to 1)
        // B's answer is written while the owner is out of reach.
        net[1].workspace.acceptGroup(group)
        net[0].workspace.removeMember(group, net[1].id)
        net[0].workspace.addMember(group, net[1].id)
        // Only B's queued answer travels to A.
        val answer = net[1].workspace.router.next(listOf(neighbor(net[0])))!!.frame
        net[0].workspace.router.receive(net[1].id, answer)
        assertFalse(net[0].groups().single().group.member(net[1].id)!!.joined)
    }
}
