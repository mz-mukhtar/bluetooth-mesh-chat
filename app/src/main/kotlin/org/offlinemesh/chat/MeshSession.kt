package org.offlinemesh.chat

import android.content.Context
import android.os.SystemClock
import com.google.crypto.tink.integration.android.AndroidKeystoreKmsClient
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.*
import java.util.UUID

internal data class MeshView(
    val self: Contact,
    val selfName: String,
    val pins: Map<Int, Contact>,
    val names: Map<Int, String>,
    val messages: List<ConversationItem>,
    val neighbors: Int,
    val summary: String,
    val recent: List<String>,
)

internal data class ConversationItem(
    val id: Id,
    val contact: Id,
    val text: String,
    val created: Long,
    val outgoing: Boolean,
    val state: String,
    val restingState: String,
)

internal fun messageState(row: Entry, now: Long, active: Set<Id> = emptySet()): String = when {
    row.delivered -> "Delivered"
    row.box == Box.SEEN || now >= row.expires -> "Expired"
    row.box == Box.OUT && row.attempts.size == Limits.PEERS && row.attempts.values.all { it.total >= 8 } -> "Failed"
    row.id in active -> "Sending"
    row.attempts.values.any { it.accepted } -> "Forwarded"
    else -> "Queued"
}

internal fun conversationItems(rows: List<Entry>, self: Id, now: Long,
    active: Set<Id> = emptySet()): List<ConversationItem> =
    rows.asSequence().filter { it.box == Box.IN || it.box == Box.OUT || it.box == Box.SEEN }
        .filter { it.history != null && it.envelope?.header?.kind == Kind.TEXT }
        .map { row ->
            val header = checkNotNull(row.envelope).header
            val outgoing = header.origin == self
            ConversationItem(row.id, if (outgoing) header.destination else header.origin,
                checkNotNull(row.history).bytes().decodeToString(), header.created, outgoing,
                if (outgoing) messageState(row, now, active) else "Received",
                if (outgoing) messageState(row, now) else "Received")
        }.distinctBy { it.id }.sortedByDescending { it.created }.take(120).toList()

internal fun stoppedView(view: MeshView): MeshView = view.copy(
    messages = view.messages.map { item -> item.copy(state = item.restingState) },
    neighbors = 0, summary = "Mesh stopped", recent = emptyList(),
)

internal fun conversationRows(live: List<Entry>, archived: List<Entry>): List<Entry> {
    val current = live.associateBy(Entry::id)
    val saved = archived.map { row ->
        current[row.id]?.takeIf { it.envelope != null }?.copy(history = row.history) ?: row
    }
    return saved + live.filter { it.history != null && saved.none { item -> item.id == it.id } }
}

private fun Id.tag() = Id.digest(bytes()).fingerprint().take(8)

internal object DevelopmentMessagePolicy {
    const val fixture = "fixture-0001"
    fun permits(text: String) = text == fixture
}

internal fun openVault(db: MeshDatabase): Vault {
    val uri = "android-keystore://org.offlinemesh.chat.master.v1"
    val create = db.get("initialized") == null
    val master = if (create) AndroidKeystoreKmsClient.getOrGenerateNewAeadKey(uri)
        else AndroidKeystoreKmsClient().getAead(uri)
    lateinit var vault: Vault
    db.transaction {
        vault = Vault(master, create, db::get, db::put)
        if (create) db.put("initialized", byteArrayOf(1))
    }
    return vault
}

/** Service-owned actor. Only the main dispatcher touches the BLE adapter. */
internal class MeshSession(
    context: Context,
    val relay: Boolean,
    private val send: (PeerHandle, ByteArray) -> Boolean,
    private val fatal: (String) -> Unit,
    private val closePeer: (PeerHandle) -> Unit,
) {
    val view = MutableStateFlow<MeshView?>(null)
    private val queue = Channel<suspend MeshSession.() -> Unit>(64)
    private val peers = mutableMapOf<PeerHandle, Neighbor>()
    private val nextSend = mutableMapOf<Id, Long>()
    private val ready = mutableSetOf<PeerHandle>()
    private val greetings = mutableMapOf<PeerHandle, Hello>()
    private lateinit var vault: Vault
    private lateinit var database: MeshDatabase
    private lateinit var router: Router
    private lateinit var journal: SqlJournal
    private var refreshView = true
    private var lastViewAt = 0L
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun nextTask(): (suspend MeshSession.() -> Unit)? = select {
        queue.onReceive { it }
        onTimeout(5000) { null }
    }

    private val job = CoroutineScope(Dispatchers.IO).launch {
        try {
            MeshStorage.writer.withLock {
                MeshDatabase(context.applicationContext, "mesh-v1.db").use { db ->
                    database = db
                    vault = openVault(db)
                    journal = SqlJournal(db, vault.protection)
                    router = Router(vault.endpoint, journal, relay)
                    val recovered = router.entries.count { it.pending }
                    if (recovered > 0) LabConsole.note("Recovered $recovered queued envelopes")
                    while (isActive) {
                        val live = router.entries.count { it.pending }
                        router.tick(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                        val expired = live - router.entries.count { it.pending }
                        if (expired > 0) LabConsole.note("Expired $expired queued envelopes")
                        schedule()
                        val present = SystemClock.elapsedRealtime()
                        if (refreshView || present - lastViewAt >= 30_000) {
                            show()
                            lastViewAt = present
                            refreshView = false
                        }
                        val task = nextTask() ?: continue
                        ensureActive()
                        router.tick(System.currentTimeMillis(), SystemClock.elapsedRealtime())
                        task()
                        refreshView = true
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            withContext(Dispatchers.Main) { fatal("Secure storage or identity unavailable · mesh stopped") }
        }
    }

    fun stop() {
        job.cancel()
        queue.cancel()
        view.value = null
    }

    private fun submit(task: suspend MeshSession.() -> Unit) {
        if (!queue.trySend(task).isSuccess && job.isActive) fatal("Mesh busy · restart to resume")
    }

    fun pin(slot: Int, contact: Contact, previous: Id?, result: (Boolean) -> Unit = {}) = submit {
        val saved = try {
            database.transaction { vault.pin(slot, contact, previous) }
            LabConsole.note("Contact $slot verified")
            show()
            true
        } catch (_: IllegalArgumentException) {
            LabConsole.note("Pin rejected · check contact and scan again")
            false
        }
        withContext(Dispatchers.Main) { result(saved) }
    }

    fun rename(slot: Int, name: String) = submit {
        try { vault.rename(slot, name.trim()) }
        catch (_: IllegalArgumentException) { LabConsole.note("Contact name rejected") }
    }

    fun renameSelf(name: String) = submit {
        try { vault.renameSelf(name.trim()) }
        catch (_: IllegalArgumentException) { LabConsole.note("Display name rejected") }
    }

    fun remove(slot: Int, expected: Id) = submit {
        try { database.transaction { vault.remove(slot, expected) } }
        catch (_: IllegalArgumentException) { LabConsole.note("Contact removal rejected") }
    }

    fun clearHistory() = submit {
        router.clearLocalHistory()
        LabConsole.note("Local message history cleared")
    }

    /** This development build accepts only the fixed synthetic payload at the service boundary. */
    fun sendDraft(slot: Int, destination: Id, draft: String) {
        if (!DevelopmentMessagePolicy.permits(draft)) {
            LabConsole.note("Personal messages remain locked until security acceptance")
            return
        }
        fixture(slot, destination)
    }

    fun fixture(slot: Int, destination: Id) = submit {
        val rows = router.entries
        if (!router.clockReady) {
            LabConsole.note("Clock moved back · correct device time before sending")
        } else if (vault.endpoint.contacts[slot]?.id != destination) {
            LabConsole.note("Contact changed · select again")
        } else if (rows.size >= Limits.SEEN || rows.count { it.box == Box.OUT } >= Limits.ROWS) {
            LabConsole.note("Queue full · fixture skipped")
        } else {
            val id = router.enqueue(destination, "fixture-0001".encodeToByteArray())
            LabConsole.note("Queued ${id.tag()} for contact $slot")
        }
    }

    fun event(event: TransportEvent) {
        when (event) {
            is TransportEvent.PeerReady -> submit {
                ready.add(event.peer)
                transmit(event.peer, Hello(vault.endpoint.identity, relay))
                greetings.remove(event.peer)?.let { greet(event.peer, it) }
            }
            is TransportEvent.PeerLost -> submit {
                ready.remove(event.peer)
                greetings.remove(event.peer)
                peers.remove(event.peer)?.let {
                    router.disconnected(it.node)
                    nextSend.remove(it.node)
                }
            }
            else -> Unit
        }
    }

    private suspend fun greet(handle: PeerHandle, hello: Hello) {
        if (handle in peers || hello.node == vault.endpoint.identity || peers.values.any { it.node == hello.node }) {
            withContext(Dispatchers.Main) { closePeer(handle) }
            return
        }
        // Each connection is a new encounter. Lifetime attempts and cooldown remain keyed by routing ID.
        peers[handle] = Neighbor(hello.node, UUID.randomUUID(), hello.relay)
        LabConsole.note("Mesh ready · link ${handle.value} · relay ${if (hello.relay) "on" else "off"}")
    }

    fun receive(handle: PeerHandle, bytes: ByteArray) = submit {
        val frame = MeshWire.decode(bytes) ?: return@submit withContext(Dispatchers.Main) { closePeer(handle) }
        if (frame is Hello) {
            if (handle in ready) greet(handle, frame)
            else {
                // The final local HELLO write callback may trail the remote greeting.
                if (greetings.size >= 4) greetings.remove(greetings.keys.first())
                greetings.putIfAbsent(handle, frame)
            }
            return@submit
        }
        val peer = peers[handle] ?: return@submit
        val duplicate = frame is Transfer && router.hasSeen(frame.envelope.header.id)
        val reply = router.receive(peer.node, frame)
        if (frame is Transfer) {
            val h = frame.envelope.header
            val status = when {
                reply !is Commit -> "Rejected"
                duplicate -> "Duplicate"
                h.destination != vault.endpoint.identity -> "Relay stored"
                h.kind == Kind.RECEIPT -> "Receipt verified"
                else -> "Inbox verified"
            }
            LabConsole.note("$status ${h.id.tag()} · link ${handle.value} · hops ${frame.hops}")
        }
        if (frame is Commit) {
            val row = router.entries.firstOrNull { it.id == frame.id }
            if (row?.digest == frame.digest && row.attempts[peer.node]?.accepted == true) {
                LabConsole.note("Link accepted ${frame.id.tag()} · link ${handle.value}")
            }
        }
        if (reply != null) transmit(handle, reply)
    }

    private suspend fun schedule() {
        if (peers.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        // Pace new exchanges at receiver refill rate. Keep paused direct neighbors visible to routing.
        val paused = nextSend.filterValues { it > now }.keys
        repeat(peers.size) {
            val next = router.next(peers.values.toList(), paused) ?: return
            nextSend[next.to] = now + 5000
            val handle = peers.entries.first { it.value.node == next.to }.key
            transmit(handle, next.frame)
        }
    }

    private suspend fun transmit(handle: PeerHandle, frame: MeshFrame) {
        val bytes = MeshWire.encode(frame)
        val queued = withContext(Dispatchers.Main) { send(handle, bytes) }
        if (!queued) {
            peers[handle]?.let { router.disconnected(it.node) }
            LabConsole.note("Link busy or lost · pending transfers keep retry limits")
        } else if (frame is Transfer) {
            LabConsole.note("Sending ${frame.envelope.header.id.tag()} · link ${handle.value} · hop ${frame.hops}")
        }
    }

    private fun show() {
        val rows = router.entries
        val summary = if (!router.clockReady) {
            "Clock moved back · mesh paused until corrected"
        } else {
            "Outbox ${rows.count { it.box == Box.OUT && it.pending }} · " +
                "relay ${rows.count { it.box == Box.RELAY }} · inbox ${rows.count { it.box == Box.IN }}"
        }
        val recent = rows.asReversed().filter { it.box == Box.OUT && it.envelope?.header?.kind == Kind.TEXT ||
            it.box == Box.SEEN && it.expires <= System.currentTimeMillis() }.take(8).map { row ->
            val status = when {
                row.delivered -> "Delivered · receipt verified"
                row.box == Box.SEEN -> "Expired"
                !vault.endpoint.pinned(checkNotNull(row.envelope).header.destination) -> "Paused · contact changed"
                row.attempts.values.any { it.accepted } -> "Link accepted · awaiting receipt"
                row.attempts.isNotEmpty() -> "Forwarding · unconfirmed"
                else -> "Queued"
            }
            "${row.id.tag()} · $status"
        }
        val history = conversationRows(rows, journal.history(120))
        view.value = MeshView(vault.endpoint.self, vault.localName, vault.endpoint.contacts, vault.names.toMap(),
            conversationItems(history, vault.endpoint.identity, System.currentTimeMillis(),
                router.activeTransfers), peers.size, summary, recent)
        MeshStorage.last.value = view.value
    }
}
