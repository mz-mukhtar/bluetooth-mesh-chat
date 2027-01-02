package org.offlinemesh.chat

import org.offlinemesh.core.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

internal enum class Step { SENT_DIRECT, OFFERED_RELAY, LINK_ACCEPTED, RECEIVED, CARRIED, RECEIPT_VERIFIED }

/** [link] is a short pseudonym of the other phone's routing ID. [hops] is the unauthenticated counter. */
internal data class TraceEvent(val step: Step, val at: Long, val link: String, val hops: Int = 0)

internal data class Trace(val message: Id, val receipt: Boolean, val destination: Id, val events: List<TraceEvent>) {
    val reference get() = message.tag()
}

/** The pseudonym a phone has in every other phone's route records. */
internal fun linkTag(node: Id) = Names.short(Id.digest(node.bytes()))

/**
 * Local forwarding evidence, kept apart from the routing journal. It is diagnostic only: losing it
 * never affects delivery.
 */
internal class Traces(private val records: Sealed, private val now: () -> Long) : RouterObserver {
    private val rows = linkedMapOf<Id, Pair<String, Trace>>()
    var forwarded = 0
        private set

    init {
        for ((key, bytes) in records.all(KIND)) {
            val trace = decode(bytes)
            rows[trace.message] = key to trace
        }
    }

    fun all(): Map<Id, Trace> = rows.mapValues { it.value.second }

    private fun add(entry: Entry, step: Step, peer: Id, hops: Int = 0) {
        val header = entry.envelope?.header ?: return
        val old = rows[entry.id]
        val event = TraceEvent(step, now(), linkTag(peer), hops)
        val events = old?.second?.events.orEmpty() + event
        // Keep the first event and the newest ones.
        val kept = if (events.size <= EVENTS) events else listOf(events.first()) + events.takeLast(EVENTS - 1)
        val trace = Trace(entry.id, header.kind == Kind.RECEIPT, header.destination, kept)
        val key = old?.first ?: records.freshKey()
        records.put(KIND, key, encode(trace))
        rows[entry.id] = key to trace
        while (rows.size > LIMIT) {
            val oldest = rows.keys.first()
            records.delete(KIND, rows.getValue(oldest).first)
            rows.remove(oldest)
        }
    }

    override fun sent(entry: Entry, peer: Id, direct: Boolean) {
        if (entry.box == Box.RELAY) forwarded++
        add(entry, if (direct) Step.SENT_DIRECT else Step.OFFERED_RELAY, peer)
    }

    override fun accepted(entry: Entry, peer: Id) = add(entry, Step.LINK_ACCEPTED, peer)
    override fun stored(entry: Entry, peer: Id, hops: Int) =
        add(entry, if (entry.box == Box.RELAY) Step.CARRIED else Step.RECEIVED, peer, hops)
    override fun delivered(original: Entry, peer: Id, receiptHops: Int) =
        add(original, Step.RECEIPT_VERIFIED, peer, receiptHops)

    fun clear() {
        rows.values.forEach { records.delete(KIND, it.first) }
        rows.clear()
    }

    private fun encode(trace: Trace): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeByte(1)
            it.write(trace.message.bytes())
            it.writeBoolean(trace.receipt)
            it.write(trace.destination.bytes())
            it.writeByte(trace.events.size)
            for (event in trace.events) {
                it.writeByte(event.step.ordinal)
                it.writeLong(event.at)
                it.writeUTF(event.link)
                it.writeByte(event.hops)
            }
        }
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): Trace {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readUnsignedByte() == 1)
        val message = Id(ByteArray(16).also(input::readFully))
        val receipt = input.readBoolean()
        val destination = Id(ByteArray(32).also(input::readFully))
        val events = List(input.readUnsignedByte()) {
            TraceEvent(Step.entries[input.readUnsignedByte()], input.readLong(), input.readUTF(), input.readUnsignedByte())
        }
        return Trace(message, receipt, destination, events)
    }

    private companion object {
        const val KIND = "trace"
        const val LIMIT = 256
        const val EVENTS = 24
    }
}

/** What the evidence supports saying about one message's route. Nothing here is inferred from a name. */
internal data class Route(val summary: String, val path: String, val lines: List<String>)

internal fun describeRoute(trace: Trace?, outgoing: Boolean, delivered: Boolean, peer: String): Route {
    val events = trace?.events.orEmpty()
    fun first(step: Step) = events.firstOrNull { it.step == step }
    val lines = events.map { event ->
        val what = when (event.step) {
            Step.SENT_DIRECT -> "Send attempt to link ${event.link}, which claims to be the recipient"
            Step.OFFERED_RELAY -> "Offered to relay link ${event.link}"
            Step.LINK_ACCEPTED -> "Link ${event.link} stored it"
            Step.RECEIVED -> "Arrived from link ${event.link} · ${event.hops} link(s) reported"
            Step.CARRIED -> "Stored for relaying from link ${event.link} · ${event.hops} link(s) reported"
            Step.RECEIPT_VERIFIED -> "Recipient receipt verified · receipt reported ${event.hops} link(s)"
        }
        "${time(event.at)} · $what"
    }
    if (!outgoing) {
        val arrival = first(Step.RECEIVED) ?: return Route("Route not recorded", "$peer → ? → This phone", lines)
        return if (arrival.hops <= 1) {
            Route("Direct · one link reported", "$peer → This phone", lines)
        } else {
            Route("Relayed · ${arrival.hops} links reported, phones in between unknown",
                "$peer → … → link ${arrival.link} → This phone", lines)
        }
    }
    val receipt = first(Step.RECEIPT_VERIFIED)
    val accepted = events.filter { it.step == Step.LINK_ACCEPTED }
    val directLinks = events.filter { it.step == Step.SENT_DIRECT }.mapTo(HashSet()) { it.link }
    val direct = accepted.firstOrNull { it.link in directLinks }
    val relay = accepted.firstOrNull { it.link !in directLinks }
    val confirmed = if (delivered || receipt != null) "Recipient receipt verified" else "Delivery not confirmed"
    return when {
        direct != null && relay == null && (receipt == null || receipt.hops <= 1) ->
            Route("$confirmed · handed over one direct link", "This phone → $peer", lines)
        relay != null && direct == null -> {
            val back = receipt?.let { " · receipt came back over ${it.hops} reported link(s)" }.orEmpty()
            Route("$confirmed · a relay took it$back", "This phone → link ${relay.link} → … → $peer", lines)
        }
        events.isEmpty() -> Route("$confirmed · route not recorded", "This phone → ? → $peer", lines)
        else -> Route("$confirmed · the path that delivered it is unknown", "This phone → ? → $peer", lines)
    }
}
