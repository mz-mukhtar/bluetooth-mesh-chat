package org.offlinemesh.chat

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class NotificationTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val posted get() = shadowOf(manager).allNotifications

    private val receiverStore = MemoryStore()
    private val master = masterKey()
    private val receiver = Vault(master, true, receiverStore)
    private val sender = phone("Secret Sender")
    private val relay = phone()
    private lateinit var net: Network
    private val arrivals = mutableListOf<Arrival>()
    private var preview = false

    @Before fun connect() {
        sender.book.save(receiver.endpoint.self, null)
        net = Network(listOf(sender.endpoint, relay.endpoint, receiver.endpoint))
        val notifier = Notifier(context)
        receiver.inbox.onArrival = { arrivals.add(it); notifier.arrived(it, preview, receiver.inbox) }
        relay.inbox.onArrival = { fail("A relay must not be notified") }
        sender.inbox.onArrival = { fail("The sender has no incoming message") }
    }

    @After fun reset() { Foreground.conversation = null }

    private fun send(text: String = "secret words") {
        net.advance(5_000)
        net.routers[0].enqueue(receiver.endpoint.identity, text.encodeToByteArray())
    }

    private fun save() = receiver.book.save(sender.endpoint.self, "Private Alias")
    private val route get() = "chat/${stableItemKey(sender.endpoint.identity)}"
    private fun Notification.words() = listOf(extras.getCharSequence(Notification.EXTRA_TITLE),
        extras.getCharSequence(Notification.EXTRA_TEXT), extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        .joinToString(" ")

    @Test fun defaultAlertHasNoNameOrTextAndOpensTheConversation() {
        save()
        send()
        net.run(0 to 2)
        val alert = posted.single()
        assertEquals(Category.PRIVATE.channel, alert.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        for (shown in listOf(alert, alert.publicVersion)) {
            assertFalse(shown.words(), shown.words().contains("secret") || shown.words().contains("Alias"))
            assertTrue(shown.words().contains("You have a new Mesh Chat message."))
        }
        val tap = shadowOf(alert.contentIntent).savedIntent
        assertEquals(route, routeFrom(tap))
    }

    @Test fun previewIsOptInAndKeepsTheLockScreenVersionGeneric() {
        save()
        preview = true
        send()
        net.run(0 to 2)
        val alert = posted.single()
        assertTrue(alert.words().contains("Private Alias"))
        assertTrue(alert.words().contains("secret words"))
        assertFalse(alert.publicVersion.words().contains("secret"))
        assertFalse(alert.publicVersion.words().contains("Alias"))
    }

    @Test fun retransmissionRestartAndRelayProduceOneAlert() {
        save()
        send()
        net.run(0 to 1, 1 to 2)
        val envelope = net.routers[0].entries.first { it.box == Box.OUT }.envelope!!
        assertEquals(1, arrivals.size)
        val again = net.restart(2)
        assertTrue(again.receive(sender.endpoint.identity, MeshFrame.Transfer(envelope, 1, 0)) is MeshFrame.Commit)
        assertEquals(1, arrivals.size)
        // Unread state is still there after a restart, without a new alert.
        val reopened = Vault(master, false, receiverStore)
        assertEquals(1, reopened.inbox.counts()[route])
    }

    @Test fun visibleMutedAndBlockedConversationsStaySilent() {
        save()
        Foreground.conversation = route
        send("one")
        net.run(0 to 2)
        assertTrue(posted.isEmpty())
        Foreground.conversation = null
        receiver.book.mute(sender.endpoint.identity, true)
        send("two")
        net.run(0 to 2)
        assertTrue(posted.isEmpty())
        assertEquals(2, receiver.inbox.counts()[route])
        receiver.book.mute(sender.endpoint.identity, false)
        receiver.book.block(sender.endpoint.identity, null)
        send("three")
        net.run(0 to 2)
        assertTrue(posted.isEmpty())
        assertEquals(2, receiver.inbox.counts()[route])
    }

    @Test fun requestsUseTheirOwnChannelAndReadingClearsTheAlert() {
        send("hello stranger")
        send("again")
        net.run(0 to 2)
        val alert = posted.single()
        assertEquals(Category.REQUEST.channel, alert.channelId)
        assertTrue(alert.words().contains("2 new Mesh Chat messages"))
        assertFalse(alert.words().contains("Secret Sender"))
        val categories = receiver.inbox.markRead(route)
        Notifier(context).read(route, categories, receiver.inbox)
        assertTrue(posted.isEmpty())
        assertTrue(Vault(master, false, receiverStore).inbox.counts().isEmpty())
    }

    @Test fun deniedNotificationsStillRecordUnread() {
        shadowOf(manager).setNotificationsEnabled(false)
        save()
        send()
        net.run(0 to 2)
        assertEquals(1, receiver.inbox.counts()[route])
    }

    @Test fun onlyConversationRoutesCanBeOpenedByIntent() {
        fun intent(route: String) = Intent().putExtra(OPEN_ROUTE, route)
        assertEquals("group/abc_-9", routeFrom(intent("group/abc_-9")))
        for (bad in listOf("Settings", "person/abc", "chat/", "chat/a/b", "chat/a\nSettings"))
            assertNull(bad, routeFrom(intent(bad)))
    }
}
