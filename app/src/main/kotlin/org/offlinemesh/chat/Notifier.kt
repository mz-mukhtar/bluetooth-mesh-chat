package org.offlinemesh.chat

import android.os.SystemClock
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** The conversation on screen right now, while the app is resumed. */
internal object Foreground {
    @Volatile var conversation: String? = null
}

internal const val OPEN_ROUTE = "org.offlinemesh.chat.OPEN"
private val ROUTE = Regex("(chat|group|channel)/[A-Za-z0-9_-]{1,64}")

/** Only a conversation route may be opened from an intent. */
internal fun routeFrom(intent: Intent?): String? = intent?.getStringExtra(OPEN_ROUTE)?.takeIf(ROUTE::matches)

/**
 * Local notifications for newly stored messages. Without the preview setting, no name or text leaves
 * the app, on the lock screen or anywhere else. Sound and vibration follow the Android channel.
 */
internal class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        for (category in Category.entries) {
            manager.createNotificationChannel(
                NotificationChannel(category.channel, category.label, NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private fun generic(count: Int) =
        if (count <= 1) "You have a new Mesh Chat message." else "You have $count new Mesh Chat messages."

    private fun open(tag: String, route: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (route != null) intent.putExtra(OPEN_ROUTE, route)
        return PendingIntent.getActivity(
            context, tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun builder(category: Category, text: String) = Notification.Builder(context, category.channel)
        .setSmallIcon(R.drawable.ic_mesh_notification)
        .setContentTitle("Mesh Chat")
        .setContentText(text)
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setAutoCancel(true)

    fun arrived(arrival: Arrival, preview: Boolean, inbox: Inbox) {
        if (arrival.muted || Foreground.conversation == arrival.conversation) return
        createChannels()
        val category = arrival.category
        val count = if (preview) inbox.counts()[arrival.conversation] ?: 1 else inbox.count(category).coerceAtLeast(1)
        val tag = if (preview) arrival.conversation else category.channel
        val hidden = builder(category, generic(count)).build()
        val notification = builder(category, generic(count)).apply {
            if (preview) {
                setContentTitle(arrival.title)
                setContentText(arrival.text.take(200))
                if (count > 1) setSubText("$count new")
            }
            setContentIntent(open(tag, if (preview) arrival.conversation else inbox.only(category)))
            setNumber(count)
            val now = SystemClock.elapsedRealtime()
            val recent = alerted[tag]?.let { now - it < QUIET } == true
            setOnlyAlertOnce(recent)
            if (!recent) alerted[tag] = now
            setVisibility(Notification.VISIBILITY_PRIVATE)
            setPublicVersion(hidden)
        }.build()
        // A denied permission or disabled channel makes Android drop this without an error.
        runCatching { manager.notify(tag, ID, notification) }
    }

    /** Remove alerts for a conversation the user has now read. */
    fun read(conversation: String, categories: Set<Category>, inbox: Inbox) {
        manager.cancel(conversation, ID)
        categories.filter { inbox.count(it) == 0 }.forEach { manager.cancel(it.channel, ID) }
    }

    /** Remove alerts that no unread entry stands behind, after history is cleared or someone blocked. */
    fun reconcile(inbox: Inbox) = runCatching {
        val unread = inbox.counts().keys
        for (shown in manager.activeNotifications.filter { it.id == ID }) {
            val tag = shown.tag ?: continue
            val category = Category.entries.firstOrNull { it.channel == tag }
            val stale = if (category != null) inbox.count(category) == 0 else tag !in unread
            if (stale) manager.cancel(tag, ID)
        }
    }

    /** Used when previews are switched off, so shown text does not linger. */
    fun cancelMessages() {
        manager.activeNotifications.filter { it.id == ID }.forEach { manager.cancel(it.tag, ID) }
    }

    private companion object {
        const val ID = 2
        const val QUIET = 20_000L
        val alerted = java.util.concurrent.ConcurrentHashMap<String, Long>()
    }
}
