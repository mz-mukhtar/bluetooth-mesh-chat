package org.offlinemesh.core

import java.util.UUID
import org.offlinemesh.core.MeshFrame.*

private class Bucket(private val burst: Int, private val interval: Long, now: Long) {
    private var updated = now
    private var balance = burst * interval
    fun take(now: Long): Boolean {
        balance = minOf(burst * interval, balance + (now - updated).coerceAtLeast(0))
        updated = now
        if (balance < interval) return false
        balance -= interval
        return true
    }
}

data class Neighbor(val node: Id, val session: UUID, val relay: Boolean)

/** Local evidence of what this phone did with an envelope. Called after the matching durable commit. */
interface RouterObserver {
    fun sent(entry: Entry, peer: Id, direct: Boolean) {}
    fun accepted(entry: Entry, peer: Id) {}
    fun stored(entry: Entry, peer: Id, hops: Int) {}
    fun delivered(original: Entry, peer: Id, receiptHops: Int) {}
}
data class Send(val to: Id, val frame: MeshFrame)

/** Call on a single worker. Pass wall time and elapsed realtime to tick before each event. */
class Router(
    private val endpoint: Endpoint,
    private val journal: Journal,
    val relay: Boolean,
    private val fresh: () -> Id = { Id.fresh() },
) {
    var observer: RouterObserver = object : RouterObserver {}
    private val rows = linkedMapOf<Id, Entry>()
    val entries get() = rows.values.toList()
    val activeTransfers: Set<Id> get() = flights.values.mapTo(mutableSetOf()) { it.id }
    fun hasSeen(id: Id) = id in rows
    fun clearLocalHistory() {
        val store = journal as HistoryJournal
        val changed = rows.values.filter { it.history != null }.map { it.copy(history = null) }
        store.clearHistory(maxOf(now, watermark), changed)
        changed.forEach { rows[it.id] = it }
    }
    /** Hide an ignored sender's old plaintext without erasing replay markers or receipts. */
    fun clearLocalHistoryFor(sender: Id) {
        val store = journal as HistoryJournal
        val changed = rows.values.filter {
            it.history != null && it.envelope?.header?.origin == sender && it.box != Box.OUT
        }.map { it.copy(history = null) }
        val archived = store.history(Limits.HISTORY).filter {
            it.envelope?.header?.origin == sender && it.box != Box.OUT
        }.map { it.id }
        store.clearHistoryFor(maxOf(now, watermark), changed, archived)
        changed.forEach { rows[it.id] = it }
    }
    var clockReady = false
        private set
    private var now = 0L
    private var lastElapsed: Long? = null
    private var watermark = 0L
    private val rates = linkedMapOf<Id, Bucket>()
    private val global = Bucket(20, 1000, 0)
    private val controlRates = linkedMapOf<Id, Bucket>()
    private val controlGlobal = Bucket(20, 1000, 0)
    private data class Flight(val id: Id, val until: Long, val offer: Boolean)
    private val flights = mutableMapOf<Id, Flight>()

    init {
        val (saved, records) = journal.load()
        watermark = saved
        require(records.size <= Limits.SEEN)
        for (record in records) {
            require(record.envelope?.header?.profile?.let { it == endpoint.profile } != false)
            require(rows.put(record.id, record) == null)
        }
    }

    private fun commit(changes: List<Entry>, deletes: List<Id> = emptyList(), admission: Admission? = null) {
        if (admission == null) journal.apply(now, changes, deletes)
        else journal.applyWithAdmission(now, changes, deletes, admission)
        admission?.committed()
        watermark = now
        deletes.forEach(rows::remove)
        changes.forEach { rows[it.id] = it }
    }

    fun tick(wall: Long, elapsed: Long) {
        val delta = lastElapsed?.let { (elapsed - it).coerceAtLeast(0) } ?: 0
        lastElapsed = elapsed
        // Freeze the high-water mark on rollback so a corrected wall clock can catch up.
        val floor = maxOf(now + delta, watermark)
        clockReady = wall > 0 && wall >= floor - 1000
        now = maxOf(wall, floor)
        if (!clockReady) lastElapsed = null
        val changed = mutableListOf<Entry>()
        val deleted = mutableListOf<Id>()
        for (row in rows.values) {
            if (now >= row.forget) deleted.add(row.id)
            else if (row.box != Box.SEEN && (now >= row.expires || !clockReady)) {
                changed.add(row.tombstone())
            }
        }
        if (changed.isNotEmpty() || deleted.isNotEmpty() || (rows.isNotEmpty() && now - watermark >= 30_000)) {
            commit(changed, deleted)
        }
        flights.entries.removeAll { it.value.until <= now || rows[it.value.id]?.pending != true }
    }

    // Finished envelopes stay for replay protection until expiry but no longer use queue space; the
    // seen limit bounds every row. Relayed ones also keep to a share of it, so that other people's
    // traffic cannot leave this phone without room for its own.
    private fun relayRoom(): Boolean {
        var kept = 0
        var waiting = 0
        for (row in rows.values) {
            if (row.box != Box.RELAY) continue
            kept++
            if (row.pending && !handedOff(row)) waiting++
        }
        return kept < Limits.RELAYED && waiting < Limits.ROWS
    }

    // Texts and receipts queue separately, so a full outbox never stops this phone acknowledging
    // what it receives. A text waits until its receipt. A receipt sent by relay is never confirmed
    // to us, so it stops holding queue space once any phone has taken it.
    fun waiting(kind: Kind) = rows.values.count {
        it.box == Box.OUT && it.pending && it.envelope?.header?.kind == kind &&
            (kind == Kind.TEXT || !handedOff(it))
    }

    /** Some phone has durably accepted a copy. */
    private fun handedOff(row: Entry) = row.attempts.values.any { it.accepted }

    private fun originate(destination: Id, kind: Kind, data: ByteArray, life: Long, links: Int): Entry {
        val header = Header(endpoint.profile, kind, fresh(), endpoint.identity, destination, now, life, links)
        check(header.id !in rows)
        val sealed = endpoint.seal(header, data)
        return Entry(header.id, sealed.digest, Box.OUT, now + life, now + life + Limits.SKEW,
            sealed, history = if (kind == Kind.TEXT && data[0] != Limits.MARK) Id(data) else null)
    }

    fun enqueue(destination: Id, text: ByteArray, life: Long = Limits.LIFE, links: Int = Limits.LINKS): Id {
        require(text.size in 1..Limits.TEXT)
        text.decodeToString(throwOnInvalidSequence = true)
        check(clockReady)
        check(room(1))
        val row = originate(destination, Kind.TEXT, text, life, links)
        commit(listOf(row))
        return row.id
    }

    /** Whether [count] more outgoing envelopes fit, so a fan-out can be stored for everyone or no one. */
    fun room(count: Int) = waiting(Kind.TEXT) + count <= Limits.ROWS &&
        rows.size + count <= Limits.SEEN

    /** Queue structured content. It is delivered and receipted like a text but is not chat history. */
    fun enqueueControl(destination: Id, content: ByteArray, life: Long = Limits.LIFE): Id {
        require(content.size in 1..Limits.STRUCTURED)
        check(clockReady)
        check(room(1))
        val row = originate(destination, Kind.TEXT, byteArrayOf(Limits.MARK) + content, life, Limits.LINKS)
        commit(listOf(row))
        return row.id
    }

    /** Stop sending envelopes that are still waiting, keeping their replay records. */
    fun cancel(ids: Collection<Id>) {
        val changed = ids.mapNotNull { rows[it] }.filter { it.box == Box.OUT && it.pending }.map { it.tombstone() }
        if (changed.isNotEmpty()) commit(changed)
        flights.entries.removeAll { it.value.id in ids }
    }

    private fun allow(peer: Id): Boolean {
        val rate = rates.getOrPut(peer) { Bucket(6, 5000, now) }
        if (rates.size > 32) rates.remove(rates.keys.first())
        return rate.take(now) && global.take(now)
    }

    private fun allowControl(peer: Id): Boolean {
        val rate = controlRates.getOrPut(peer) { Bucket(12, 1000, now) }
        if (controlRates.size > 32) controlRates.remove(controlRates.keys.first())
        return rate.take(now) && controlGlobal.take(now)
    }

    /** Only call after the link's mesh greeting. Transport write callbacks never enter this method. */
    fun receive(peer: Id, frame: MeshFrame): MeshFrame? = when (frame) {
        is Hello -> null
        is Report, is PublicOffer, is PublicRequest, is PublicItem -> null
        is Offer -> {
            if (!allowControl(peer)) null else {
                val known = rows[frame.id]
                when {
                    !clockReady || !relay || frame.hops >= Limits.LINKS -> Reject(frame.id)
                    known == null -> Request(frame.id)
                    known.digest != frame.digest || known.box == Box.SEEN -> Reject(frame.id)
                    known.box == Box.RELAY && known.hops > frame.hops -> Request(frame.id)
                    else -> Commit(frame.id, frame.digest)
                }
            }
        }
        is Transfer -> {
            val value = frame.envelope
            if (accept(peer, frame)) Commit(value.header.id, value.digest) else Reject(value.header.id)
        }
        is Commit -> {
            val row = rows[frame.id]
            if (flights[peer]?.id == frame.id && row?.digest == frame.digest) {
                val attempt = row.attempts.getValue(peer).copy(accepted = true, retryAt = now + Limits.TIMEOUT)
                commit(listOf(row.copy(attempts = row.attempts + (peer to attempt))))
                flights.remove(peer)
                observer.accepted(row, peer)
            }
            null
        }
        is Reject -> {
            if (flights[peer]?.id == frame.id) flights.remove(peer)
            null
        }
        is Request -> {
            val flight = flights[peer]
            val row = rows[frame.id]
            if (flight?.id == frame.id && flight.offer && row?.pending == true &&
                (row.box != Box.OUT || reachable(checkNotNull(row.envelope).header))) {
                flights[peer] = flight.copy(offer = false)
                transfer(row)
            } else null
        }
    }

    private fun accept(peer: Id, frame: Transfer): Boolean {
        val value = frame.envelope
        val h = value.header
        if (!clockReady || h.profile != endpoint.profile || h.origin == endpoint.identity || h.created > now + Limits.SKEW ||
            frame.hops !in 1..h.maxLinks || frame.age !in 0 until h.lifetime) return false
        val expires = minOf(h.created + h.lifetime, now + h.lifetime - frame.age)
        if (expires <= now) return false
        val local = h.destination == endpoint.identity
        if (!local && (!relay || frame.hops == h.maxLinks)) return false
        val existing = rows[h.id]
        if (existing != null) {
            if (existing.digest != value.digest) return false
            // A second copy of a receipt already used is acknowledged again, so that whoever carried
            // it stops offering it.
            if (existing.box == Box.SEEN) return local && h.kind == Kind.RECEIPT
            if (!local && frame.hops < existing.hops && existing.previous != peer) {
                commit(listOf(existing.copy(hops = frame.hops, previous = peer, expires = minOf(existing.expires, expires))))
            }
            if (local && h.kind == Kind.TEXT && peer == h.origin) resendReceipt(h.id, h.origin)
            return true
        }
        if (rows.size >= Limits.SEEN || !allow(peer)) return false
        // A relay cannot verify an envelope, so it remembers it only as long as it arrived to live:
        // otherwise nearly expired junk would fill the ledger for a day.
        val forget = (if (local) h.created + h.lifetime else expires) + Limits.SKEW
        val row = Entry(h.id, value.digest, if (local) Box.IN else Box.RELAY, expires, forget, value, peer, frame.hops)
        if (!local) {
            if (!relayRoom()) return false
            commit(listOf(row))
            observer.stored(row, peer, frame.hops)
            return true
        }
        val opened = endpoint.open(value) ?: return false
        val data = opened.data
        when (h.kind) {
            Kind.TEXT -> {
                val text = opened.history
                val limit = if (text == null) Limits.STRUCTURED else Limits.TEXT
                if (data.size !in 1..limit || rows.size + 2 > Limits.SEEN ||
                    waiting(Kind.RECEIPT) >= Limits.ROWS) return false
                if (text != null && runCatching { text.decodeToString(throwOnInvalidSequence = true) }.isFailure) {
                    return false
                }
                // A receipt remembers which message it answers, so it can be sent again.
                val receipt = originate(h.origin, Kind.RECEIPT, h.id.bytes() + value.digest.bytes(), Limits.LIFE,
                    Limits.LINKS).copy(previous = h.id)
                check(receipt.id != h.id)
                commit(listOf(row.copy(history = text?.let(::Id)), receipt),
                    admission = endpoint.prepareAdmission(value))
                observer.stored(row, peer, frame.hops)
            }
            Kind.RECEIPT -> {
                if (data.size != 48) return false
                val original = rows[Id(data.copyOfRange(0, 16))] ?: return false
                val header = original.envelope?.header ?: return false
                if (original.box != Box.OUT || original.delivered || header.kind != Kind.TEXT ||
                    header.destination != h.origin || header.origin != h.destination ||
                    original.digest != Id(data.copyOfRange(16, 48))) return false
                commit(listOf(original.copy(delivered = true), row.tombstone()))
                observer.delivered(original, peer, frame.hops)
            }
        }
        return true
    }

    // The sender delivered the message again after the usual pause, so it has no receipt, whoever
    // claimed to have taken it. The direct attempt limit still applies.
    private fun resendReceipt(message: Id, sender: Id) {
        val receipt = rows.values.firstOrNull { it.box == Box.OUT && it.previous == message } ?: return
        val attempt = receipt.attempts[sender]?.takeIf { it.accepted && it.retryAt <= now } ?: return
        commit(listOf(receipt.copy(attempts = receipt.attempts + (sender to attempt.copy(accepted = false, retryAt = now)))))
    }

    // A receipt was already encrypted and durably addressed while the sender descriptor was
    // available. Ignoring that sender later must not strand the authenticated receipt.
    private fun reachable(header: Header) =
        header.kind == Kind.RECEIPT || endpoint.pinned(header.destination)

    private fun transfer(row: Entry): Transfer {
        val value = checkNotNull(row.envelope)
        return Transfer(value, row.hops + 1, value.header.lifetime - (row.expires - now))
    }

    private fun attempt(row: Entry, peer: Neighbor, direct: Boolean): Attempt? {
        val previous = row.attempts[peer.node]
        // Reserve the final slot for a future direct encounter.
        if (previous == null && row.attempts.size >= (if (direct) Limits.PEERS else Limits.PEERS - 1)) return null
        // An acceptance is only a claim by whoever holds that node ID. For this phone's own text it
        // pauses direct delivery for a long while; the verified receipt alone ends it. A short pause
        // would fill a busy link with resends while receipts still wait their turn.
        if (previous != null) {
            val accepted = previous.accepted
            if (accepted && !(direct && row.box == Box.OUT)) return null
            if (previous.retryAt + (if (accepted) Limits.RECEIPT_WAIT else 0) > now) return null
        }
        // A spent budget ends relay offers. Direct delivery can resume on the same live link
        // after cooldown if the recipient verifies a sender later. The lifetime and direct cap
        // bound this even if the link never disconnects.
        if (previous != null && previous.total >= (if (direct) Limits.DIRECT_TRIES else Limits.TRIES)) return null
        val count = if (previous?.session == peer.session) previous.count else 0
        if (count >= 3 && !direct) return null
        val total = previous?.total ?: 0
        val interval = if (direct && total >= Limits.TRIES) 3_600_000L
            else minOf(300_000L, Limits.TIMEOUT + (Limits.TIMEOUT shl total))
        return Attempt(peer.session, count + 1, total + 1, now + interval)
    }

    fun disconnected(peer: Id) { flights.remove(peer) }

    /** Whether a private exchange is waiting on this link. */
    fun busy(peer: Id) = peer in flights

    /** Reserve one attempt durably before handing any bytes to the adapter. */
    fun next(neighbors: List<Neighbor>, paused: Set<Id> = emptySet()): Send? {
        require(neighbors.size <= 4)
        val ready = neighbors.associateBy { it.node }
        // Receipts first, since they free the other phone's queue, then this phone's texts. What some
        // phone has already taken comes after what nobody has, and carried envelopes come last.
        val ordered = rows.values.filter { it.pending }.sortedBy { row ->
            val header = checkNotNull(row.envelope).header
            val taken = if (header.kind == Kind.RECEIPT) handedOff(row)
                else row.attempts[header.destination]?.accepted == true
            when {
                row.box == Box.RELAY -> if (handedOff(row)) 4 else 3
                taken -> 2
                header.kind == Kind.RECEIPT -> 0
                else -> 1
            }
        }
        for (direct in listOf(true, false)) {
            for (row in ordered) {
                if (!row.pending || (!relay && row.box == Box.RELAY) || flights.values.any { it.id == row.id }) continue
                val h = checkNotNull(row.envelope).header
                if (row.box == Box.OUT && !reachable(h)) continue
                val accepted = row.attempts[h.destination]
                if (accepted?.accepted == true && accepted.retryAt > now) continue
                val target = ready[h.destination]
                if (!direct && (row.hops + 1 >= h.maxLinks || (target != null && attempt(row, target, true) != null))) continue
                val candidates = if (direct) listOfNotNull(target) else neighbors
                for (peer in candidates) {
                    if (peer.node in paused || peer.node in flights || peer.node == h.origin || peer.node == row.previous ||
                        (!direct && (!peer.relay || peer.node == h.destination))) continue
                    val attempt = attempt(row, peer, direct) ?: continue
                    commit(listOf(row.copy(attempts = row.attempts + (peer.node to attempt))))
                    flights[peer.node] = Flight(row.id, now + Limits.TIMEOUT, !direct)
                    observer.sent(row, peer.node, direct)
                    return Send(peer.node, if (direct) transfer(row) else Offer(row.id, row.digest, row.hops + 1))
                }
            }
        }
        return null
    }
}
