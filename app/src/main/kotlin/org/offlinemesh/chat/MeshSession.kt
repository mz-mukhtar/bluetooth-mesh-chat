package org.offlinemesh.chat

import android.content.Context
import android.os.SystemClock
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystoreKmsClient
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.withLock
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.*
import java.util.UUID

internal fun openVault(db: MeshDatabase): Vault {
    val uri = "android-keystore://org.offlinemesh.chat.master.v1"
    val create = db.get("initialized") == null
    val master = if (create) AndroidKeystoreKmsClient.getOrGenerateNewAeadKey(uri)
        else AndroidKeystoreKmsClient().getAead(uri)
    return unlockVault(db, master, create)
}

/** Keyset creation and format migration commit together or not at all. */
internal fun unlockVault(db: MeshDatabase, master: Aead, create: Boolean): Vault {
    lateinit var vault: Vault
    db.transaction {
        vault = Vault(master, create, db)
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
    private val lastIncomingDropNote = AtomicLong(0)
    private val peers = mutableMapOf<PeerHandle, Neighbor>()
    private val facts = mutableMapOf<PeerHandle, MeshLink>()
    private val readyFacts = mutableMapOf<PeerHandle, TransportEvent.PeerReady>()
    private val lost = linkedMapOf<Id, MeshLink>()
    private val nextPublic = mutableMapOf<Id, Long>()
    private val preferences = UiPreferences(context)
    private lateinit var sharing: TopologySharing
    private val nextSend = mutableMapOf<Id, Long>()
    private val ready = mutableSetOf<PeerHandle>()
    private val greetings = mutableMapOf<PeerHandle, Hello>()
    private lateinit var workspace: Workspace
    private val notifier = Notifier(context.applicationContext)
    private val vault get() = workspace.vault
    private val router get() = workspace.router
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
                MeshDatabase(context.applicationContext, MeshStorage.DATABASE).use { db ->
                    workspace = Workspace(db, openVault(db), relay)
                    notifier.createChannels()
                    vault.inbox.onArrival = { notifier.arrived(it, preferences.previews, vault.inbox) }
                    sharing = TopologySharing { preferences.topology }
                    vault.bulletin.carry = { preferences.carry }
                    val recovered = router.entries.count { it.pending }
                    if (recovered > 0) LabConsole.note("Recovered $recovered queued envelopes")
                    while (isActive) {
                        val live = router.entries.count { it.pending }
                        workspace.tick()
                        val expired = live - router.entries.count { it.pending }
                        if (expired > 0) LabConsole.note("Expired $expired queued envelopes")
                        workspace.flushGroups()
                        schedule()
                        offerPublic()
                        shareTopology()
                        val present = SystemClock.elapsedRealtime()
                        if (refreshView || present - lastViewAt >= 30_000) {
                            show()
                            lastViewAt = present
                            refreshView = false
                        }
                        val task = nextTask() ?: continue
                        ensureActive()
                        workspace.tick()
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

    private fun submit(
        dropIncomingOnFull: Boolean = false, refusable: Boolean = false, task: suspend MeshSession.() -> Unit,
    ): Boolean {
        val accepted = queue.trySend(task).isSuccess
        if (!accepted && job.isActive) {
            if (dropIncomingOnFull) {
                val now = SystemClock.elapsedRealtime()
                val last = lastIncomingDropNote.get()
                if (now - last >= 60_000 && lastIncomingDropNote.compareAndSet(last, now))
                    LabConsole.note("Incoming mesh frames dropped · queue busy")
            } else if (!refusable) fatal("Mesh busy · restart to resume")
        }
        return accepted
    }

    /** Runs a user operation on the actor and returns after it is durably committed. */
    suspend fun <T> perform(action: Workspace.() -> T): T {
        val result = CompletableDeferred<T>()
        val closed = job.invokeOnCompletion { result.completeExceptionally(Refused("Mesh stopped")) }
        val submitted = submit(refusable = true) {
            try {
                result.complete(workspace.action())
                notifier.reconcile(vault.inbox)
                show()
            } catch (e: Refused) {
                result.completeExceptionally(e)
            } catch (e: Exception) {
                // An unexpected storage failure stops the secure actor.
                result.completeExceptionally(Refused("Could not store that change securely"))
                throw e
            }
        }
        if (!submitted) result.completeExceptionally(Refused("Mesh is stopped or busy"))
        try { return result.await() }
        finally { closed.dispose() }
    }

    fun event(event: TransportEvent) {
        when (event) {
            is TransportEvent.PeerReady -> submit {
                ready.add(event.peer)
                readyFacts[event.peer] = event
                transmit(event.peer, Hello(vault.endpoint.identity, relay))
                greetings.remove(event.peer)?.let { greet(event.peer, it) }
            }
            is TransportEvent.PeerLost -> submit {
                ready.remove(event.peer)
                greetings.remove(event.peer)
                readyFacts.remove(event.peer)
                facts.remove(event.peer)?.let {
                    lost[it.node] = it.copy(seenAt = SystemClock.elapsedRealtime())
                    if (lost.size > 16) lost.remove(lost.keys.first())
                }
                peers.remove(event.peer)?.let {
                    router.disconnected(it.node)
                    sharing.topology.disconnected(it.node)
                    vault.bulletin.disconnected(it.node)
                    nextPublic.remove(it.node)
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
        val event = readyFacts[handle]
        facts[handle] = MeshLink(hello.node, hello.relay, event?.rssi,
            event?.role == LinkRole.CENTRAL, SystemClock.elapsedRealtime())
        lost.remove(hello.node)
        LabConsole.note("Mesh ready · link ${handle.value} · relay ${if (hello.relay) "on" else "off"}")
    }

    fun receive(handle: PeerHandle, bytes: ByteArray) = submit(dropIncomingOnFull = true) {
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
        if (frame is Report) {
            val forward = sharing.receive(peer.node, frame.bytes, relay, System.currentTimeMillis(),
                SystemClock.elapsedRealtime())
            if (forward != null) for (other in peers.keys.filter { it != handle }) offer(other, forward)
            return@submit
        }
        if (frame is PublicOffer || frame is PublicRequest || frame is PublicItem) {
            val reply = workspace.receivePublic(peer.node, frame)
            // Best effort: public traffic never disconnects the private exchange on a busy link.
            if (reply != null) {
                val bytes = MeshWire.encode(reply)
                withContext(Dispatchers.Main) { send(handle, bytes) }
            }
            return@submit
        }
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

    /** Reports are best effort: a busy link skips one and no message retry budget is touched. */
    private suspend fun offer(handle: PeerHandle, report: ByteArray) {
        val bytes = MeshWire.encode(Report(report))
        withContext(Dispatchers.Main) { send(handle, bytes) }
    }

    private suspend fun shareTopology() {
        val report = sharing.due(facts.values.toList(), relay, System.currentTimeMillis(),
            SystemClock.elapsedRealtime()) ?: return
        for (handle in peers.keys.toList()) offer(handle, report)
    }

    /** Private exchanges go first. A link idle of them gets at most one public offer every 5 s. */
    private suspend fun offerPublic() {
        val now = SystemClock.elapsedRealtime()
        vault.bulletin.expire(System.currentTimeMillis())
        for ((handle, peer) in peers.entries.toList()) {
            if ((nextPublic[peer.node] ?: 0) > now) continue
            val offer = workspace.publicOffer(peer.node) ?: continue
            nextPublic[peer.node] = now + 5_000
            val bytes = MeshWire.encode(offer)
            withContext(Dispatchers.Main) { send(handle, bytes) }
        }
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
        val now = SystemClock.elapsedRealtime()
        lost.values.removeAll { now - it.seenAt >= Topology.FORGET }
        view.value = workspace.view(peers.values.map { it.node }.toSet(), router.activeTransfers,
            facts.values.toList(), summary, recent,
            NetworkState(lost.values.toList(), sharing.topology.snapshot(now), sharing.ownAlias, now))
        // Stop can arrive while this snapshot is being built.
        MeshStorage.last.value = if (job.isActive) view.value else view.value?.let(::stoppedView)
    }
}
