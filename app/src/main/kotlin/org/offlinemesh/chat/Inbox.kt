package org.offlinemesh.chat

import org.offlinemesh.core.Admission
import org.offlinemesh.core.Id

internal enum class Category(val channel: String, val label: String) {
    PRIVATE("messages_private", "Private messages"),
    REQUEST("messages_request", "Message requests and invitations"),
    GROUP("messages_group", "Group messages"),
    PUBLIC("messages_public", "Public announcements"),
}

/** A newly stored message. [conversation] is the screen route that shows it. */
internal data class Arrival(
    val conversation: String, val category: Category, val title: String, val text: String, val muted: Boolean,
)

/** Persistent unread state. Entries are written in the transaction that stores their message. */
internal class Inbox(private val records: Sealed) {
    private class Unread(val conversation: String, val category: Category)

    private val rows = linkedMapOf<String, Unread>()
    /** Called only after a new message is durably committed. */
    var onArrival: (Arrival) -> Unit = {}

    init {
        for ((key, bytes) in records.all(KIND)) {
            val (conversation, category) = bytes.decodeToString().split('\n')
            rows[key] = Unread(conversation, Category.valueOf(category))
        }
    }

    fun counts(): Map<String, Int> = rows.values.groupingBy { it.conversation }.eachCount()

    fun count(category: Category) = rows.values.count { it.category == category }

    /** The single unread conversation of a category, if there is exactly one. */
    fun only(category: Category): String? =
        rows.values.filter { it.category == category }.mapTo(HashSet()) { it.conversation }.singleOrNull()

    fun arrival(message: Id, arrival: Arrival): Admission {
        val key = stableItemKey(message)
        return object : Admission {
            override fun persist() {
                records.put(KIND, key, "${arrival.conversation}\n${arrival.category.name}".encodeToByteArray())
                if (key !in rows && rows.size >= LIMIT) records.delete(KIND, rows.keys.first())
            }

            override fun committed() {
                if (key !in rows && rows.size >= LIMIT) rows.remove(rows.keys.first())
                rows[key] = Unread(arrival.conversation, arrival.category)
                onArrival(arrival)
            }
        }
    }

    /** Returns the categories that had unread entries for this conversation. */
    fun markRead(conversation: String): Set<Category> {
        val matching = rows.entries.filter { it.value.conversation == conversation }.map { it.key to it.value.category }
        for ((key, _) in matching) {
            records.delete(KIND, key)
            rows.remove(key)
        }
        return matching.mapTo(HashSet()) { it.second }
    }

    fun clear() {
        rows.keys.toList().forEach { records.delete(KIND, it) }
        rows.clear()
    }

    private companion object {
        const val KIND = "unread"
        const val LIMIT = 512
    }
}
