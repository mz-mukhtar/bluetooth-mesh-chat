package org.offlinemesh.core

import java.nio.ByteBuffer

data class ReportedPeer(val alias: Id, val relay: Boolean)

/** What one participating phone says about its own links. A claim, not a proven fact. */
data class TopologyReport(
    val key: Id,
    val sequence: Int,
    val created: Long,
    val relay: Boolean,
    /** Links to phones that share no report, counted but never identified. */
    val anonymous: Int,
    val peers: List<ReportedPeer>,
)

data class Reporter(val alias: Id, val report: TopologyReport, val heardAt: Long, val link: Id?, val stale: Boolean)

/**
 * Bounded store of opt-in neighbor reports. Reporting keys are temporary, one per mesh session. A
 * report is forwarded at most once, to direct links only. Single-threaded.
 */
class Topology(private val verify: (key: ByteArray, signed: ByteArray, signature: ByteArray) -> Boolean) {
    private class Heard(var report: TopologyReport, var at: Long)

    private val reporters = linkedMapOf<Id, Heard>()
    private val firstHand = mutableMapOf<Id, Id>()
    private var tokens = BURST * REFILL
    private var refilled = 0L

    class Accepted(val forward: ByteArray?)

    fun aliasOf(link: Id): Id? = firstHand[link]

    fun disconnected(link: Id) { firstHand.remove(link) }

    /** [wall] checks the sender's timestamp; [now] is this phone's monotonic time. */
    fun accept(link: Id, own: Id?, bytes: ByteArray, wall: Long, now: Long): Accepted? {
        val parsed = parse(bytes) ?: return null
        val (report, ttl) = parsed
        val alias = alias(report.key)
        if (alias == own) return null
        if (report.created !in wall - Limits.SKEW..wall + Limits.SKEW) return null
        val old = reporters[alias]
        val signedLength = bytes.size - SIGNATURE - 1
        fun signed() = verify(report.key.bytes(), DOMAIN + bytes.copyOf(signedLength),
            bytes.copyOfRange(signedLength, signedLength + SIGNATURE))
        // A forwarded copy can overtake the original. The original still says which link the reporter is on.
        if (old != null && ttl == 1 && old.report == report && alias !in firstHand.values && signed()) {
            firstHand[link] = alias
            return Accepted(null)
        }
        if (old != null && (old.report.key != report.key || report.sequence <= old.report.sequence ||
                now - old.at < MIN_INTERVAL)) return null
        tokens = minOf(BURST * REFILL, tokens + (now - refilled).coerceAtLeast(0))
        refilled = now
        if (tokens < REFILL) return null
        tokens -= REFILL
        // The signature is checked only after the cheap limits.
        if (!signed()) return null
        purge(now)
        if (old == null && reporters.size >= MAX_REPORTERS) return null
        reporters[alias] = Heard(report, now)
        // Only an unforwarded report says which link its reporter is on.
        if (ttl == 1) {
            firstHand.values.removeAll { it == alias }
            firstHand[link] = alias
        }
        return Accepted(if (ttl == 1) bytes.copyOf().also { it[it.size - 1] = 0 } else null)
    }

    private fun purge(now: Long) {
        reporters.entries.removeAll { now - it.value.at >= FORGET }
        firstHand.values.retainAll(reporters.keys)
    }

    fun snapshot(now: Long): List<Reporter> {
        purge(now)
        val links = firstHand.entries.associate { it.value to it.key }
        return reporters.map { (alias, heard) ->
            Reporter(alias, heard.report, heard.at, links[alias], now - heard.at >= FRESH)
        }.sortedBy { it.alias.bytes().joinToString("") { byte -> "%02x".format(byte) } }
    }

    companion object {
        const val INTERVAL = 30_000L
        const val FRESH = 90_000L
        const val FORGET = 600_000L
        const val MAX_REPORTERS = 32
        const val MAX_PEERS = 4
        const val MAX_BYTES = 192
        private const val MIN_INTERVAL = 20_000L
        private const val BURST = 10L
        private const val REFILL = 2_000L
        private const val SIGNATURE = 64
        private val DOMAIN = "OfflineMesh/Topology/v1".encodeToByteArray()

        fun alias(key: Id) = Id(Id.digest(key.bytes()).bytes().copyOf(8))

        fun encode(report: TopologyReport, sign: (ByteArray) -> ByteArray): ByteArray {
            require(report.key.size == 32 && report.sequence > 0 && report.peers.size <= MAX_PEERS)
            require(report.anonymous in 0..MAX_PEERS && report.peers.all { it.alias.size == 8 })
            val body = ByteBuffer.allocate(48 + report.peers.size * 9)
                .put(1).put(report.key.bytes()).putInt(report.sequence).putLong(report.created)
                .put(if (report.relay) 1 else 0).put(report.anonymous.toByte()).put(report.peers.size.toByte())
            report.peers.forEach { body.put(it.alias.bytes()).put(if (it.relay) 1 else 0) }
            val signed = body.array()
            val signature = sign(DOMAIN + signed)
            require(signature.size == SIGNATURE)
            return signed + signature + byteArrayOf(1)
        }

        private fun parse(bytes: ByteArray): Pair<TopologyReport, Int>? = runCatching {
            require(bytes.size in 48 + SIGNATURE + 1..MAX_BYTES)
            val b = ByteBuffer.wrap(bytes)
            fun flag() = b.get().toInt().also { require(it in 0..1) } == 1
            require(b.get().toInt() == 1)
            val key = b.readId(32)
            val sequence = b.int
            require(sequence > 0)
            val created = b.long
            val relay = flag()
            val anonymous = b.get().toInt()
            val count = b.get().toInt()
            require(anonymous in 0..MAX_PEERS && count in 0..MAX_PEERS && b.remaining() == count * 9 + SIGNATURE + 1)
            val peers = List(count) { ReportedPeer(b.readId(8), flag()) }
            val ttl = bytes.last().toInt()
            require(ttl in 0..1)
            TopologyReport(key, sequence, created, relay, anonymous, peers) to ttl
        }.getOrNull()
    }
}
