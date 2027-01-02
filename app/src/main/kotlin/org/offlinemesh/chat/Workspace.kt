package org.offlinemesh.chat

import android.os.SystemClock
import org.offlinemesh.core.*

internal data class MeshView(
    val self: Contact,
    val selfName: String,
    /** The signed identity card shown as this phone's QR code. */
    val card: String,
    val people: List<Person>,
    val messages: List<ConversationItem>,
    val neighbors: Int,
    val summary: String,
    val recent: List<String>,
    val unsaved: List<Unsaved> = emptyList(),
    val links: List<MeshLink> = emptyList(),
    val pending: Int = 0,
    /** Unread messages by conversation route. */
    val unread: Map<String, Int> = emptyMap(),
    val traces: Map<Id, Trace> = emptyMap(),
    val network: NetworkState = NetworkState(),
) {
    val contacts get() = people.filter { it.saved }.sortedBy { it.display.lowercase() }
    fun person(id: Id) = people.firstOrNull { it.id == id }
}

/** Network observations of the running session. Empty while the mesh is stopped. */
internal data class NetworkState(
    val lost: List<MeshLink> = emptyList(),
    val reporters: List<Reporter> = emptyList(),
    val ownAlias: Id? = null,
    val observedAt: Long = 0,
    /** Envelopes this phone handed onward for others since the mesh started. */
    val forwarded: Int = 0,
    val relayStored: Int = 0,
)

internal data class ConversationItem(
    val id: Id,
    val contact: Id,
    val text: String,
    val created: Long,
    val outgoing: Boolean,
    val state: String,
    val restingState: String,
    /** Why an outgoing text has not been delivered yet, using only what this device knows. */
    val note: String? = null,
)

internal const val SPENT = "Retries spent"

internal fun messageState(row: Entry, now: Long, active: Set<Id> = emptySet()): String {
    val direct = row.envelope?.header?.destination?.let(row.attempts::get)
    return when {
        row.delivered -> "Delivered"
        row.box == Box.SEEN || now >= row.expires -> "Expired"
        row.id in active -> "Sending"
        row.attempts.values.any { it.accepted } -> "Forwarded"
        direct != null && direct.total >= Limits.DIRECT_TRIES -> SPENT
        else -> "Queued"
    }
}

internal const val STOPPED_NOTE = "Mesh stopped · sends after you start it"
internal const val SPENT_NOTE = "No more direct attempts · only a relay can still carry it before it expires"

/** [connected] is null while the mesh is stopped. */
internal fun waitingNote(row: Entry, state: String, connected: Set<Id>?): String? {
    val destination = row.envelope?.header?.destination ?: return null
    return when {
        state == "Delivered" || state == "Expired" || state == "Sending" -> null
        state == SPENT -> SPENT_NOTE
        connected == null -> STOPPED_NOTE
        state == "Forwarded" -> "Awaiting verified delivery receipt"
        destination !in connected -> "Waiting for recipient connection"
        row.attempts[destination] != null -> "No recipient acceptance yet · retry when eligible"
        else -> null
    }
}

internal fun conversationItems(rows: List<Entry>, self: Id, now: Long,
    active: Set<Id> = emptySet(), connected: Set<Id>? = null): List<ConversationItem> =
    rows.asSequence().filter { it.box == Box.IN || it.box == Box.OUT || it.box == Box.SEEN }
        .filter { it.history != null && it.envelope?.header?.kind == Kind.TEXT }
        .map { row ->
            val header = checkNotNull(row.envelope).header
            val outgoing = header.origin == self
            val state = if (outgoing) messageState(row, now, active) else "Received"
            ConversationItem(row.id, if (outgoing) header.destination else header.origin,
                checkNotNull(row.history).bytes().decodeToString(), header.created, outgoing,
                state,
                if (outgoing) messageState(row, now) else "Received",
                if (outgoing) waitingNote(row, state, connected) else null)
        }.distinctBy { it.id }.sortedByDescending { it.created }.take(Limits.HISTORY).toList()

internal fun stoppedView(view: MeshView): MeshView = view.copy(
    messages = view.messages.map { item ->
        item.copy(state = item.restingState, note = when {
            !item.outgoing -> null
            item.restingState == SPENT -> SPENT_NOTE
            item.restingState == "Queued" || item.restingState == "Forwarded" -> STOPPED_NOTE
            else -> null
        })
    },
    neighbors = 0, summary = "Mesh stopped", recent = emptyList(), links = emptyList(), network = NetworkState(),
)

internal fun conversationRows(live: List<Entry>, archived: List<Entry>): List<Entry> {
    val current = live.associateBy(Entry::id)
    val saved = archived.map { row ->
        current[row.id]?.takeIf { it.envelope != null }?.copy(history = row.history) ?: row
    }
    val known = saved.mapTo(HashSet()) { it.id }
    return saved + live.filter { it.history != null && it.id !in known }
}

internal fun Id.tag() = Id.digest(bytes()).fingerprint().take(8)

internal object DevelopmentMessagePolicy {
    const val fixture = "fixture-0001"
    data class Draft(val bytes: ByteArray?, val error: String?) {
        val valid get() = bytes != null
        val size get() = bytes?.size ?: 0
    }

    fun validate(text: String): Draft {
        if (text.isBlank()) return Draft(null, "Write a message first")
        val bytes = runCatching { text.encodeToByteArray(throwOnInvalidSequence = true) }
            .getOrElse { return Draft(null, "Message contains invalid Unicode") }
        if (bytes.size > Limits.TEXT) return Draft(null, "Message exceeds ${Limits.TEXT} UTF-8 bytes")
        return Draft(bytes, null)
    }
}

/**
 * Every durable operation, shared by the running mesh actor and by edits made while it is stopped.
 * Only one thread may use it at a time.
 */
internal class Workspace(
    private val db: MeshDatabase,
    val vault: Vault,
    relay: Boolean,
    private val wall: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    val journal = SqlJournal(db, vault.protection)
    val router = Router(vault.endpoint, journal, relay)
    val traces = Traces(vault.records, wall).also { router.observer = it }
    private val book get() = vault.book
    private val endpoint get() = vault.endpoint

    fun tick() = router.tick(wall(), elapsed())

    private fun <T> atomically(block: () -> T): T {
        var result: T? = null
        db.transaction { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun ready(destination: Id) {
        tick()
        if (!router.clockReady) throw Refused("Device clock changed · correct time before sending")
        val person = book[destination]
        if (person?.saved != true) throw Refused("Save this contact before sending")
        if (person.blocked) throw Refused("Unblock this identity before sending")
        val rows = router.entries
        if (rows.size >= Limits.SEEN || rows.count { it.box == Box.OUT && it.pending } >= Limits.ROWS) {
            throw Refused("Outbox full · try later")
        }
    }

    /** Returns after the encrypted envelope is durably queued. The draft is never logged. */
    fun send(destination: Id, draft: String): Id {
        val checked = DevelopmentMessagePolicy.validate(draft)
        if (!checked.valid) throw Refused(checkNotNull(checked.error))
        ready(destination)
        val id = router.enqueue(destination, checkNotNull(checked.bytes))
        LabConsole.note("Queued ${id.tag()}")
        return id
    }

    fun addContact(scanned: Scanned, alias: String, replacing: Id? = null): Person = atomically {
        book.save(scanned.contact, alias, scanned.name, scanned.revision, replacing, wall())
    }

    /** Save someone who wrote first, after the user compared fingerprints. */
    fun saveRequest(id: Id): Person = atomically {
        val request = endpoint.request(id) ?: throw Refused("This sender is no longer waiting")
        book.save(request.contact, null, request.name, request.revision, now = wall())
    }

    fun rename(id: Id, alias: String) = book.rename(id, alias)
    fun mute(id: Id, muted: Boolean) = book.mute(id, muted)
    fun markRead(conversation: String) = vault.inbox.markRead(conversation)
    fun renameSelf(name: String) = atomically { vault.renameSelf(name) }
    fun remove(id: Id) = atomically { book.remove(id) }

    fun block(id: Id) = atomically {
        val request = endpoint.request(id)
        // An unsaved sender's messages go with them. A saved contact's history stays.
        if (book[id]?.saved != true) router.clearLocalHistoryFor(id)
        book.block(id, request?.contact, request?.name.orEmpty())
        vault.inbox.markRead("chat/${stableItemKey(id)}")
    }

    fun unblock(id: Id) = atomically { book.unblock(id) }

    fun ignore(sender: Id) = atomically {
        router.clearLocalHistoryFor(sender)
        endpoint.forget(sender)
        vault.inbox.markRead("chat/${stableItemKey(sender)}")
    }

    fun clearHistory() = atomically {
        router.clearLocalHistory()
        vault.inbox.clear()
        traces.clear()
    }

    /** [connected] is null while the mesh is stopped. */
    fun view(
        connected: Set<Id>?, active: Set<Id> = emptySet(), links: List<MeshLink> = emptyList(),
        summary: String = "Mesh stopped", recent: List<String> = emptyList(), network: NetworkState = NetworkState(),
    ): MeshView {
        val rows = router.entries
        val history = conversationRows(rows, journal.history(Limits.HISTORY))
        return MeshView(
            endpoint.self, vault.localName, vault.card(), book.people,
            conversationItems(history, endpoint.identity, wall(), active, connected),
            links.size, summary, recent, endpoint.unsaved, links,
            rows.count { it.box == Box.OUT && it.pending && it.envelope?.header?.kind == Kind.TEXT },
            vault.inbox.counts(), traces.all(),
            network.copy(forwarded = traces.forwarded, relayStored = rows.count { it.box == Box.RELAY }),
        )
    }
}
