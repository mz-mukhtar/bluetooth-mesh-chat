package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.PublicItem
import org.offlinemesh.core.MeshFrame.PublicOffer
import org.offlinemesh.core.MeshFrame.PublicRequest
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class PublicChannelTest {
    private fun refused(action: () -> Unit) = assertThrows(Refused::class.java) { action() }

    private fun wire(frame: MeshFrame) = checkNotNull(MeshWire.decode(MeshWire.encode(frame)))

    /** Offer public items over these links, in both directions, for a number of five second turns. */
    private fun Phones.spread(vararg edges: Pair<Int, Int>, rounds: Int = 12) {
        val links = edges.toList() + edges.map { it.second to it.first }
        repeat(rounds) {
            later(5_000)
            for ((from, to) in links) {
                val offer = this[from].workspace.publicOffer(this[to].id) ?: continue
                val request = this[to].workspace.receivePublic(this[from].id, wire(offer)) ?: continue
                val item = this[from].workspace.receivePublic(this[to].id, wire(request)) ?: continue
                assertNull(this[to].workspace.receivePublic(this[from].id, wire(item)))
            }
        }
    }

    private fun shortId(bytes: ByteArray) = Id(Id.digest(bytes).bytes().copyOf(16))

    /** Hand signed bytes to a phone over a link, as a hostile neighbor could. */
    private fun Phones.inject(to: Int, bytes: ByteArray, channel: Id, hops: Int = 1, link: Int = 99) {
        val from = Id(ByteArray(32) { link.toByte() })
        val target = this[to].workspace
        target.receivePublic(from, PublicOffer(shortId(bytes), channel))
            ?.let { target.receivePublic(from, wire(PublicItem(hops, bytes))) }
    }

    private fun Phones.signedPost(
        author: Int, channel: Id, text: String, created: Long = clock, life: Long = PublicContent.POST_LIFE,
    ): ByteArray {
        val endpoint = this[author].workspace.vault.endpoint
        return PublicContent.encode(
            PublicContent.Post(channel, endpoint.self, created, life, this[author].name, text), endpoint::signPublic,
        )
    }

    private fun Phones.code(phone: Int, channel: Id) =
        PublicContent.code(checkNotNull(this[phone].workspace.bulletin[channel]).bytes)

    private fun Phones.texts(phone: Int, channel: Id) =
        this[phone].view().channels.single { it.channel.id == channel }.posts.map { it.text }

    private fun Phones.unread(phone: Int, channel: Id) =
        this[phone].view().unread["channel/${stableItemKey(channel)}"] ?: 0

    /** Phone 0 owns a channel that every other phone joins. */
    private fun channel(net: Phones, announcement: Boolean): Id {
        val id = net[0].workspace.createChannel("Campus", "News", announcement)
        for (index in 1 until net.all.size) net[index].workspace.joinChannel(net.code(0, id))
        return id
    }

    @Test fun announcementsReachSubscribersAndOnlyPublishersPost() {
        val net = Phones("A", "B")
        val id = channel(net, announcement = true)
        val alerts = mutableListOf<Arrival>()
        net[1].workspace.vault.inbox.onArrival = { alerts.add(it) }
        net[0].workspace.post(id, "ሰላም campus")
        refused { net[1].workspace.post(id, "not a publisher") }
        net.spread(0 to 1)
        assertEquals(listOf("ሰላም campus"), net.texts(1, id))
        assertEquals(1, net.unread(1, id))
        // Channel notifications are off until the user turns them on.
        assertTrue(alerts.single().muted)
        assertEquals(Category.PUBLIC, alerts.single().category)
        net[1].workspace.notifyChannel(id, true)
        net[0].workspace.post(id, "second")
        net.spread(0 to 1)
        assertFalse(alerts.last().muted)
        // Public content creates no contact, request or private message.
        assertTrue(net[1].view().contacts.isEmpty())
        assertTrue(net[1].view().unsaved.isEmpty())
        assertTrue(net[1].view().messages.isEmpty())
    }

    @Test fun discussionLetsAnyoneJoinedPostAndSurvivesRestart() {
        val net = Phones("A", "B")
        val id = channel(net, announcement = false)
        net[1].workspace.post(id, "from B")
        net.spread(0 to 1)
        assertEquals(listOf("from B"), net.texts(0, id))
        net[0].restart()
        assertEquals(listOf("from B"), net.texts(0, id))
        assertEquals(1, net.unread(0, id))
    }

    @Test fun longNamesInOtherScriptsAreKept() {
        val name = "ሀ".repeat(Capacity.NAME_CHARS)
        val net = Phones(name, "B")
        val id = net[0].workspace.createChannel(name, "", true)
        net[1].workspace.joinChannel(net.code(0, id))
        net[0].workspace.post(id, "hello")
        net.spread(0 to 1)
        val view = net[1].view().channels.single()
        assertEquals(name, view.channel.descriptor.name)
        assertEquals(name, view.posts.single().authorName)
    }

    @Test fun forgedAndUnauthorizedContentIsRefused() {
        val net = Phones("A", "B", "C")
        val id = channel(net, announcement = true)
        val other = net[2].workspace.createChannel("Other", "", false)

        // C cannot sign a descriptor in A's name, and a changed code is not accepted.
        val mine = checkNotNull(net[0].workspace.bulletin[id]).descriptor
        val forged = PublicContent.encode(mine.copy(revision = 2, publishers = listOf(net[2].id)),
            net[2].workspace.vault.endpoint::signPublic)
        assertNull(PublicContent.parse(forged))
        val changed = checkNotNull(net[0].workspace.bulletin[id]).bytes.clone().also { it[it.size - 1]++ }
        refused { net[1].workspace.joinChannel(PublicContent.code(changed)) }

        net.inject(1, net.signedPost(2, id, "unauthorized announcement"), id)
        net.inject(1, net.signedPost(0, id, "tampered").also { it[it.size - 70]++ }, id)
        // A post signed for another channel cannot be passed off under this one.
        net.inject(1, net.signedPost(2, other, "wrong channel"), id)
        net.inject(1, net.signedPost(0, id, "from the future", created = net.clock + Limits.SKEW + 60_000), id)
        net.inject(1, net.signedPost(0, id, "expired", created = net.clock - 10_000, life = 1_000), id)
        // Bytes nobody asked for are ignored.
        net[1].workspace.receivePublic(net[0].id, PublicItem(1, net.signedPost(0, id, "unrequested")))
        assertTrue(net.texts(1, id).isEmpty())
        assertEquals(0, net.unread(1, id))

        net.inject(1, net.signedPost(0, id, "genuine"), id)
        assertEquals(listOf("genuine"), net.texts(1, id))
    }

    @Test fun replayRateAndStorageLimitsHold() {
        val net = Phones("A", "B", "C", "D")
        val id = channel(net, announcement = false)
        val first = net.signedPost(1, id, "once")
        net.inject(0, first, id)
        assertNull(net[0].workspace.receivePublic(net[2].id, PublicOffer(shortId(first), id)))

        // One author gets six posts a minute.
        net.later(60_000)
        repeat(10) { net.inject(0, net.signedPost(1, id, "burst $it"), id, link = it) }
        assertEquals(1 + 6, net.texts(0, id).size)
        // Fresh identities do not get past the limit for the whole phone.
        net.later(60_000)
        val before = net.texts(0, id).size
        for (author in 1..3) repeat(6) { net.inject(0, net.signedPost(author, id, "$author-$it"), id, link = it) }
        assertEquals(before + 10, net.texts(0, id).size)

        repeat(Capacity.POSTS + 6) {
            net.later(10_000)
            net.inject(0, net.signedPost(1, id, "post $it"), id)
        }
        val kept = net.texts(0, id)
        assertEquals(Capacity.POSTS, kept.size)
        assertEquals("post ${Capacity.POSTS + 5}", kept.last())
    }

    @Test fun linkBudgetAndExpiryStopForwarding() {
        val net = Phones("A", "B", "C")
        val id = channel(net, announcement = false)
        net.inject(0, net.signedPost(2, id, "far away"), id, hops = MeshFrame.PUBLIC_LINKS)
        assertEquals(listOf("far away"), net.texts(0, id))
        assertNull(net[0].workspace.publicOffer(net[1].id))
        assertNull(MeshWire.decode(MeshWire.encode(PublicItem(MeshFrame.PUBLIC_LINKS + 1, byteArrayOf(1)))))

        net[0].workspace.post(id, "short lived")
        net.later(PublicContent.POST_LIFE + 1)
        net[0].workspace.bulletin.expire(net.clock)
        // A joined channel keeps its history but no longer forwards it.
        assertEquals(2, net.texts(0, id).size)
        assertNull(net[0].workspace.publicOffer(net[1].id))
    }

    @Test fun carryingIsOptInAndLeavesNoTraceInTheRelaysChats() {
        val net = Phones("A", "R", "B")
        val id = net[0].workspace.createChannel("Campus", "", true)
        net[2].workspace.joinChannel(net.code(0, id))
        net[0].workspace.post(id, "through the relay")
        net.spread(0 to 1, 1 to 2)
        assertTrue(net.texts(2, id).isEmpty())

        net[1].workspace.bulletin.carry = { true }
        net.later(PublicContent.REOFFER)
        net.spread(0 to 1, 1 to 2)
        assertEquals(listOf("through the relay"), net.texts(2, id))
        assertEquals(2, net[2].view().channels.single().posts.single().links)
        assertTrue(net[1].view().channels.isEmpty())
        assertTrue(net[1].view().unread.isEmpty())
    }

    @Test fun relayOffPassesOnNothingFromOthersButStillSendsAndReceives() {
        val net = Phones("A", "B", "C", relayOff = setOf(1))
        val id = channel(net, announcement = false)
        net[1].workspace.bulletin.carry = { true }
        val other = net[2].workspace.createChannel("Elsewhere", "", false)
        net[0].workspace.joinChannel(net.code(2, other))
        net[0].workspace.post(id, "from A")
        net[2].workspace.post(other, "carried nowhere")
        net.spread(0 to 1, 1 to 2)
        // B receives what reaches it, and passes none of it on.
        assertEquals(listOf("from A"), net.texts(1, id))
        assertTrue(net.texts(2, id).isEmpty())
        assertTrue(net.texts(0, other).isEmpty())
        // Its own posts still go out.
        net[1].workspace.post(id, "from B")
        net.later(PublicContent.REOFFER)
        net.spread(0 to 1, 1 to 2)
        assertEquals(listOf("from B"), net.texts(2, id))
        assertTrue("from B" in net.texts(0, id))
    }

    @Test fun joiningLaterOnAnOpenLinkStillBringsThePost() {
        val net = Phones("A", "B")
        val id = net[0].workspace.createChannel("Campus", "", true)
        net[0].workspace.post(id, "before you joined")
        net.spread(0 to 1, rounds = 2)
        net[1].workspace.joinChannel(net.code(0, id))
        net.later(PublicContent.REOFFER)
        net.spread(0 to 1, rounds = 2)
        assertEquals(listOf("before you joined"), net.texts(1, id))
        // Once it has been sent it is not offered on this link again.
        net.later(PublicContent.REOFFER)
        assertNull(net[0].workspace.publicOffer(net[1].id))
    }

    @Test fun ownerChangesToPublishersSpread() {
        val net = Phones("A", "B", "C")
        net.scan(0, 1)
        val id = channel(net, announcement = true)
        refused { net[1].workspace.setPublisher(id, net[1].id, true) }
        net[0].workspace.setPublisher(id, net[1].id, true)
        net.spread(0 to 1, 1 to 2)
        net[1].workspace.post(id, "new publisher")
        net.spread(0 to 1, 1 to 2)
        assertEquals(listOf("new publisher"), net.texts(2, id))
    }

    @Test fun joiningUsesANewerPublisherListAlreadyCarried() {
        val net = Phones("A", "R", "B")
        net.scan(0, 2)
        val id = net[0].workspace.createChannel("Campus", "", true)
        val oldCode = net.code(0, id)
        net[0].workspace.setPublisher(id, net[2].id, true)
        net[1].workspace.bulletin.carry = { true }
        net.spread(0 to 1)
        net[1].workspace.joinChannel(oldCode)
        assertEquals(listOf(net[2].id), net[1].workspace.bulletin[id]!!.descriptor.publishers)
    }

    @Test fun privateExchangesGoFirst() {
        val net = Phones("A", "B")
        val id = channel(net, announcement = true)
        net.scan(0, 1)
        net[0].workspace.post(id, "public")
        net[0].workspace.send(net[1].id, "private")
        assertNotNull(net[0].workspace.router.next(listOf(Neighbor(net[1].id, UUID(0, 1), true))))
        assertNull(net[0].workspace.publicOffer(net[1].id))
        net[0].workspace.router.disconnected(net[1].id)
        assertNotNull(net[0].workspace.publicOffer(net[1].id))
    }

    @Test fun leavingBlockingAndClearingRemovePosts() {
        val net = Phones("A", "B", "C")
        val id = channel(net, announcement = false)
        net[1].workspace.post(id, "from B")
        net[2].workspace.post(id, "from C")
        net.spread(0 to 1, 0 to 2)
        assertEquals(2, net.unread(0, id))

        // B is only a public author to A: not a contact and not a request.
        net[0].workspace.block(net[1].id)
        assertEquals(listOf("from C"), net.texts(0, id))
        net.later(60_000)
        net.inject(0, net.signedPost(1, id, "again"), id)
        assertEquals(listOf("from C"), net.texts(0, id))

        net[0].workspace.clearHistory()
        assertTrue(net.texts(0, id).isEmpty())
        net[2].workspace.leaveChannel(id)
        assertTrue(net[2].view().channels.isEmpty())
        assertEquals(0, net.unread(2, id))
        net[2].restart()
        assertTrue(net[2].view().channels.isEmpty())
    }

    @Test fun joinedChannelsAreCapped() {
        val net = Phones("A")
        repeat(Capacity.CHANNELS) { net[0].workspace.createChannel("c$it", "", false) }
        refused { net[0].workspace.createChannel("one more", "", false) }
    }

    @Test fun publicRequestsAreAnsweredOnlyForOfferedItems() {
        val net = Phones("A", "B")
        val id = channel(net, announcement = true)
        net[0].workspace.post(id, "x")
        val offer = checkNotNull(net[0].workspace.publicOffer(net[1].id))
        val stranger = Id(ByteArray(32) { 7 })
        assertNull(net[0].workspace.receivePublic(stranger, PublicRequest(offer.item)))
        assertNotNull(net[0].workspace.receivePublic(net[1].id, PublicRequest(offer.item)))
        assertNull(net[0].workspace.receivePublic(net[1].id, PublicRequest(offer.item)))
    }
}
