package org.offlinemesh.chat

import org.offlinemesh.core.*
import java.util.UUID
import kotlin.random.Random

/**
 * Many complete phones (real routing, cryptography and SQLite) on a simulated radio. Each step is one
 * second and paces sends as MeshSession does. Links can be cut, restored and made lossy, all from one
 * seed. A phone has at most four links, as on the BLE adapter.
 */
internal class Sim(size: Int, relayOff: Set<Int> = emptySet(), seed: Int = 1) {
    val net = Phones(*Array(size) { "n$it" }, relayOff = relayOff)
    private val random = Random(seed)
    private val links = linkedMapOf<Pair<Int, Int>, UUID>()
    private val near = Array(size) { linkedMapOf<Int, UUID>() }
    private val nextSend = Array(size) { mutableMapOf<Id, Long>() }
    private val index = net.all.withIndex().associate { it.value.id to it.index }
    private var connections = 0L
    /** Chance that any one frame is lost. */
    var loss = 0.0

    class Sent(val from: Int, val to: Int, val text: String, val at: Long, val id: Id) {
        var arrived: Long? = null
        var copies = 0
    }

    val sent = linkedMapOf<String, Sent>()
    var refused = 0
        private set
    var frames = 0L
        private set
    private val size = net.all.size

    init {
        net.all.indices.forEach(::watch)
    }

    private fun watch(node: Int) {
        net[node].workspace.vault.inbox.onArrival = { arrival ->
            sent[arrival.text]?.takeIf { it.to == node }?.let {
                it.copies++
                if (it.arrived == null) it.arrived = net.clock
            }
        }
    }

    fun connect(a: Int, b: Int) {
        val key = minOf(a, b) to maxOf(a, b)
        if (a == b || key in links) return
        require(near[a].size < 4 && near[b].size < 4) { "A phone has at most four links" }
        val session = UUID(1, ++connections)
        links[key] = session
        near[a][b] = session
        near[b][a] = session
    }

    fun disconnect(a: Int, b: Int) {
        if (links.remove(minOf(a, b) to maxOf(a, b)) == null) return
        near[a].remove(b)
        near[b].remove(a)
        net[a].workspace.router.disconnected(net[b].id)
        net[b].workspace.router.disconnected(net[a].id)
    }

    fun isolate(node: Int) = near[node].keys.toList().forEach { disconnect(node, it) }
    fun linked(a: Int, b: Int) = b in near[a]
    fun degree(node: Int) = near[node].size

    fun line() = (0 until size - 1).forEach { connect(it, it + 1) }
    fun ring() { line(); if (size > 2) connect(size - 1, 0) }
    fun tree(children: Int = 3) = (1 until size).forEach { connect((it - 1) / children, it) }

    fun restart(node: Int) {
        val current = near[node].keys.toList()
        current.forEach { disconnect(node, it) }
        net[node].restart()
        nextSend[node].clear()
        watch(node)
        current.forEach { connect(node, it) }
    }

    fun introduce(a: Int, b: Int) { net.scan(a, b); net.scan(b, a) }

    /** Queue a text. False when the phone refuses it. */
    fun send(from: Int, to: Int, text: String): Boolean = try {
        val id = net[from].workspace.send(net[to].id, text)
        sent[text] = Sent(from, to, text, net.clock, id)
        true
    } catch (_: Refused) {
        refused++
        false
    }

    private fun carry(from: Int, to: Int, first: MeshFrame) {
        var source = from
        var target = to
        var frame: MeshFrame? = first
        while (frame != null) {
            frames++
            if (loss > 0 && random.nextDouble() < loss) return
            val decoded = checkNotNull(MeshWire.decode(MeshWire.encode(frame)))
            frame = net[target].workspace.router.receive(net[source].id, decoded)
            source = target.also { target = source }
        }
    }

    fun step() {
        net.later(1_000)
        net.all.forEach { it.workspace.tick() }
        for (node in 0 until size) {
            if (near[node].isEmpty()) continue
            val neighbors = near[node].map { (other, session) ->
                Neighbor(net[other].id, session, net[other].relay)
            }
            val paused = nextSend[node].filterValues { it > net.clock }.keys.toMutableSet()
            repeat(neighbors.size) {
                val next = net[node].workspace.router.next(neighbors, paused) ?: return@repeat
                nextSend[node][next.to] = net.clock + 5_000
                paused.add(next.to)
                carry(node, index.getValue(next.to), next.frame)
            }
        }
    }

    /** Step until [done] or for at most [seconds] simulated seconds. */
    fun run(seconds: Int, done: () -> Boolean = { false }) {
        repeat(seconds) {
            if (done()) return
            step()
        }
    }

    fun arrived() = sent.values.count { it.arrived != null }
    fun duplicates() = sent.values.sumOf { maxOf(0, it.copies - 1) }

    /** Messages the sender has a verified receipt for. */
    fun confirmed(): List<Sent> {
        val delivered = net.all.indices.map { node ->
            net[node].workspace.router.entries.filter { it.delivered }.mapTo(HashSet()) { it.id }
        }
        return sent.values.filter { it.id in delivered[it.from] }
    }

    fun falselyConfirmed() = confirmed().count { it.arrived == null }

    /** Median and 95th percentile simulated delivery time in seconds. */
    fun latency(): Pair<Long, Long> {
        val times = sent.values.mapNotNull { message -> message.arrived?.let { (it - message.at) / 1_000 } }.sorted()
        if (times.isEmpty()) return 0L to 0L
        return times[times.size / 2] to times[(times.size * 95 / 100).coerceAtMost(times.size - 1)]
    }
}
