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
    val groups: List<GroupView> = emptyList(),
    val channels: List<ChannelView> = emptyList(),
) {
    val contacts get() = people.filter { it.saved }.sortedBy { it.display.lowercase() }
    fun person(id: Id) = people.firstOrNull { it.id == id }
}

internal data class CopyState(val to: Id, val envelope: Id, val state: String)

internal data class GroupItem(
    val id: Id, val sender: Id, val created: Long, val text: String, val outgoing: Boolean,
    val status: String, val copies: List<CopyState>,
) {
    /** Unique on this phone. Two members can choose the same message ID. */
    val key: Id get() = Id(Id.digest(sender.bytes() + id.bytes()).bytes().copyOf(16))
}

internal data class GroupView(val group: Group, val messages: List<GroupItem>)

/** "Delivered to all" only when every recipient's own receipt was verified. */
internal fun groupStatus(states: List<String>): String {
    val total = states.size
    val delivered = states.count { it == "Delivered" }
    val failed = states.count { it == "Expired" || it == "Cancelled" || it == SPENT }
    return when {
        total == 0 -> "Received"
        delivered == total -> "Delivered to all $total"
        delivered == 0 && failed == 0 && states.all { it == "Queued" } -> "Queued for $total"
        delivered == 0 && failed == 0 && states.any { it == "Sending" } -> "Sending to $total"
        else -> "Delivered to $delivered of $total" +
            (if (total - delivered - failed > 0) " · ${total - delivered - failed} pending" else "") +
            (if (failed > 0) " · $failed failed or expired" else "")
    }
}

internal data class PostItem(
    val id: Id, val author: Id, val authorName: String, val text: String, val created: Long,
    val outgoing: Boolean, val links: Int,
)

internal data class ChannelView(val channel: Channel, val posts: List<PostItem>)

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
    /** Who wrote an incoming group message. */
    val sender: String? = null,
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
internal const val PAUSED_NOTE = "Not sending · you removed or blocked this identity"

/** [connected] is null while the mesh is stopped. */
internal fun waitingNote(
    row: Entry, state: String, connected: Set<Id>?, sendable: (Id) -> Boolean = { true },
): String? {
    val destination = row.envelope?.header?.destination ?: return null
    return when {
        state == "Delivered" || state == "Expired" || state == "Sending" -> null
        state == SPENT -> SPENT_NOTE
        state == "Queued" && !sendable(destination) -> PAUSED_NOTE
        connected == null -> STOPPED_NOTE
        state == "Forwarded" -> "Awaiting verified delivery receipt"
        destination !in connected -> "Waiting for recipient connection"
        row.attempts[destination] != null -> "No recipient acceptance yet · retry when eligible"
        else -> null
    }
}

internal fun conversationItems(rows: List<Entry>, self: Id, now: Long,
    active: Set<Id> = emptySet(), connected: Set<Id>? = null,
    sendable: (Id) -> Boolean = { true }): List<ConversationItem> =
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
                if (outgoing) waitingNote(row, state, connected, sendable) else null)
        }.distinctBy { it.id }.sortedByDescending { it.created }.take(Limits.HISTORY).toList()

internal fun stoppedView(view: MeshView): MeshView = view.copy(
    messages = view.messages.map { item ->
        item.copy(state = item.restingState, note = when {
            !item.outgoing -> null
            item.note == PAUSED_NOTE -> PAUSED_NOTE
            item.restingState == SPENT -> SPENT_NOTE
            item.restingState == "Queued" || item.restingState == "Forwarded" -> STOPPED_NOTE
            else -> null
        })
    },
    neighbors = 0, summary = "Mesh stopped", recent = emptyList(), links = emptyList(), network = NetworkState(),
    groups = view.groups.map { entry ->
        entry.copy(messages = entry.messages.map { item ->
            val copies = item.copies.map { if (it.state == "Sending") it.copy(state = "Queued") else it }
            if (copies == item.copies) item else item.copy(copies = copies, status = groupStatus(copies.map { it.state }))
        })
    },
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
    private val relay: Boolean,
    private val wall: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    val journal = SqlJournal(db, vault.protection)
    val router = Router(vault.endpoint, journal, relay)
    val traces = Traces(vault.records, wall)
    val bulletin get() = vault.bulletin
    private val groups get() = vault.groups
    private val book get() = vault.book
    private val endpoint get() = vault.endpoint

    init {
        router.observer = object : RouterObserver by traces {
            override fun delivered(original: Entry, peer: Id, receiptHops: Int) {
                traces.delivered(original, peer, receiptHops)
                groups.delivered(original.id)
            }

            override fun sent(entry: Entry, peer: Id, direct: Boolean) = traces.sent(entry, peer, direct)
            override fun accepted(entry: Entry, peer: Id) = traces.accepted(entry, peer)
            override fun stored(entry: Entry, peer: Id, hops: Int) = traces.stored(entry, peer, hops)
        }
    }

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
        if (!router.room(1)) throw Refused("Outbox full · try later")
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

    private fun advertised(person: Person) = person.advertised

    private fun selectable(id: Id): Person {
        val person = book[id]
        if (person?.saved != true || person.blocked) throw Refused("Choose verified, unblocked contacts")
        return person
    }

    fun createGroup(name: String, members: List<Id>): Id = atomically {
        groups.create(name, endpoint.ownName, members.distinct().map { id ->
            selectable(id).let { it.contact to advertised(it) }
        }).id
    }.also { flushGroups() }

    private fun <T> membership(action: GroupBook.() -> T): T = atomically { groups.action() }.also { flushGroups() }

    fun addMember(group: Id, contact: Id) = membership {
        val person = selectable(contact)
        add(group, person.contact, advertised(person))
    }
    fun removeMember(group: Id, member: Id) = membership { remove(group, member) }
    fun renameGroup(group: Id, name: String) = membership { rename(group, name) }
    fun closeGroup(group: Id) = membership { close(group) }
    fun resendGroup(group: Id) = membership { resend(group) }
    fun acceptGroup(group: Id) = membership {
        accept(group)
        vault.inbox.markRead("group/${stableItemKey(group)}")
    }
    fun leaveGroup(group: Id) = membership {
        leave(group)
        vault.inbox.markRead("group/${stableItemKey(group)}")
    }
    fun muteGroup(group: Id, muted: Boolean) = membership { mute(group, muted) }
    fun deleteGroup(group: Id) = membership {
        delete(group)
        vault.inbox.markRead("group/${stableItemKey(group)}")
    }

    private fun channelViews(): List<ChannelView> = bulletin.channels.map { channel ->
        ChannelView(channel, bulletin.posts(channel.id).map { (item, post) ->
            PostItem(item.id, post.author.id, post.name, post.text, post.created,
                post.author.id == endpoint.identity, item.links)
        })
    }

    fun createChannel(name: String, description: String, announcement: Boolean): Id =
        atomically { bulletin.create(name, description, announcement).id }
    fun joinChannel(code: String): Id = atomically { bulletin.join(code).id }
    fun leaveChannel(id: Id) = atomically {
        bulletin.leave(id)
        vault.inbox.markRead("channel/${stableItemKey(id)}")
    }
    fun notifyChannel(id: Id, enabled: Boolean) = bulletin.notify(id, enabled)
    fun setPublisher(id: Id, publisher: Id, allowed: Boolean) =
        atomically { bulletin.setPublisher(id, publisher, allowed, wall()) }
    fun post(channel: Id, text: String) = atomically { bulletin.post(channel, text, endpoint.ownName, wall()) }

    /** The next public item for a link, and nothing while a private exchange is waiting on it. */
    fun publicOffer(link: Id) = if (router.busy(link)) null else bulletin.offer(link, wall(), relay)

    /** A public frame from a direct link. A post and its unread entry commit together, then it alerts. */
    fun receivePublic(link: Id, frame: MeshFrame): MeshFrame? {
        var unread: Admission? = null
        val reply = atomically { bulletin.receive(link, frame, relay, wall()) { unread = it } }
        unread?.committed()
        return reply
    }

    /** One logical message, one encrypted copy per joined recipient, stored for all or none. */
    fun sendGroup(groupId: Id, draft: String): Id {
        val checked = DevelopmentMessagePolicy.validate(draft)
        if (!checked.valid) throw Refused(checkNotNull(checked.error))
        val group = groups[groupId] ?: throw Refused("That group is no longer on this phone")
        if (group.closed || group.status != Membership.JOINED) throw Refused("You are not in this group")
        val recipients = group.members.filter {
            it.joined && it.id != endpoint.identity && it.id !in endpoint.blocked
        }
        if (recipients.isEmpty()) throw Refused("No one else has joined yet")
        tick()
        if (!router.clockReady) throw Refused("Device clock changed · correct time before sending")
        if (!router.room(recipients.size)) throw Refused("Outbox full · try later")
        val content = GroupContent.Message(group.id, group.revision, Id.fresh(), wall(), draft)
        atomically {
            val copies = recipients.map { Copy(it.id, router.enqueueControl(it.id, content.encode())) }
            groups.addOutgoing(GroupMessage(group.id, content.id, endpoint.identity, content.created, draft, copies))
        }
        return content.id
    }

    /**
     * Queue membership notices that are due and stop copies to people who are out. The due list is
     * stored, so a full queue or a restart only delays a notice.
     */
    fun flushGroups() {
        val due = groups.groups.any { it.announce.isNotEmpty() || it.answer }
        if (due) tick()
        if (due && router.clockReady) for (current in groups.groups) {
            for (target in current.announce) {
                val group = checkNotNull(groups[current.id])
                if (target in endpoint.blocked || endpoint.member(target) == null && book[target]?.saved != true) {
                    groups.save(group.copy(announce = group.announce - target))
                    continue
                }
                if (!router.room(1)) break
                atomically {
                    group.sent[target]?.let { router.cancel(listOf(it)) }
                    val roster = GroupContent.Roster(group.id, group.revision, group.closed, group.name, group.members)
                    val envelope = router.enqueueControl(target, roster.encode())
                    groups.save(group.copy(announce = group.announce - target, sent = group.sent + (target to envelope)))
                }
            }
            val group = checkNotNull(groups[current.id])
            if (group.answer && router.room(1) && endpoint.pinned(group.owner)) {
                atomically {
                    val answer = GroupContent.Answer(group.id, group.revision, group.status == Membership.JOINED)
                    router.enqueueControl(group.owner, answer.encode())
                    groups.save(group.copy(answer = false))
                }
            }
        }
        cancelOutsiders()
    }

    private fun cancelOutsiders() {
        val stale = groups.messages.flatMap { message ->
            val group = groups[message.group]
            message.copies.filter { copy ->
                !copy.delivered && (group == null || group.closed || group.status != Membership.JOINED ||
                    group.member(copy.to) == null)
            }.map { it.envelope }
        }
        if (stale.isNotEmpty()) router.cancel(stale)
    }

    private fun groupViews(active: Set<Id>): List<GroupView> {
        val rows = router.entries.associateBy { it.id }
        val now = wall()
        val messages = groups.messages.groupBy { it.group }
        return groups.groups.map { group ->
            GroupView(group, messages[group.id].orEmpty().sortedBy { it.created }.map { message ->
                val outgoing = message.sender == endpoint.identity
                val copies = message.copies.map { copy ->
                    val row = rows[copy.envelope]
                    CopyState(copy.to, copy.envelope, when {
                        copy.delivered || row?.delivered == true -> "Delivered"
                        group.member(copy.to) == null -> "Cancelled"
                        row == null -> "Expired"
                        else -> messageState(row, now, active)
                    })
                }
                GroupItem(message.id, message.sender, message.created, message.text, outgoing,
                    if (outgoing) groupStatus(copies.map { it.state }) else "Received", copies)
            })
        }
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
        // A public author may be neither a contact nor a requester.
        val author = vault.bulletin.channels.firstNotNullOfOrNull { channel ->
            vault.bulletin.posts(channel.id).firstOrNull { it.second.author.id == id }?.second
        }
        // Block first: it can be refused, and nothing may be cleared then.
        book.block(id, request?.contact ?: author?.author ?: groups.peer(id),
            request?.name ?: author?.name.orEmpty())
        // An unsaved sender's messages go with them. A saved contact's history stays.
        if (book[id]?.saved != true) router.clearLocalHistoryFor(id)
        vault.bulletin.purge(id).forEach { vault.inbox.markRead(it.route) }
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
        groups.clearMessages()
        bulletin.clearPosts()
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
            conversationItems(history, endpoint.identity, wall(), active, connected, endpoint::pinned),
            links.size, summary, recent, endpoint.unsaved, links,
            rows.count { it.box == Box.OUT && it.pending && it.envelope?.header?.kind == Kind.TEXT },
            vault.inbox.counts(), traces.all(),
            network.copy(forwarded = traces.forwarded, relayStored = rows.count { it.box == Box.RELAY }),
            groupViews(active), channelViews(),
        )
    }
}
