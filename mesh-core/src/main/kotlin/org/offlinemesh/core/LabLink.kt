package org.offlinemesh.core

import java.util.UUID

class FixtureLedger {
    enum class Result { NEW, DUPLICATE, CONFLICT }

    private val recent = object : LinkedHashMap<Pair<UUID, Int>, FixtureKind>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<UUID, Int>, FixtureKind>?): Boolean =
            size > 256
    }

    fun accept(peer: UUID, fixture: LabFixture): Result {
        val key = peer to fixture.number
        return when (recent[key]) {
            null -> {
                recent[key] = fixture.kind
                Result.NEW
            }
            fixture.kind -> Result.DUPLICATE
            else -> Result.CONFLICT
        }
    }
}

fun preferredRole(local: UUID, peer: UUID): LinkRole =
    if (local.toString() < peer.toString()) LinkRole.CENTRAL else LinkRole.PERIPHERAL

/** With two links to one peer, true if [newer] should replace the ready [existing] one. */
fun replacesExisting(newer: LinkRole, existing: LinkRole, local: UUID, peer: UUID): Boolean =
    newer != existing && newer == preferredRole(local, peer)

/** One serialized connection. Its owner starts one platform operation per [nextPacket] result. */
class LabLink(
    private val local: UUID,
    mtu: Int,
    private val ledger: FixtureLedger,
    private val clock: () -> Long,
    private val received: (LabFixture) -> Unit,
    private val accepted: (number: Int, elapsedMs: Long) -> Unit,
) {
    private var profile = Profile.FIXTURE
    private var meshGreetingBy: Long? = null
    private var greeted = false
    private var onMesh: ((ByteArray) -> Unit)? = null
    private val meshQueue = ArrayDeque<LabFrame.Mesh>()

    fun configureMesh(mode: Profile, receive: (ByteArray) -> Unit) {
        check(mode != Profile.FIXTURE && transferId == 0)
        profile = mode
        onMesh = receive
    }

    fun queueMesh(data: ByteArray): Boolean {
        if (!ready || onMesh == null || meshQueue.size >= 8 || data.size !in 2..2304) return false
        meshQueue.addLast(LabFrame.Mesh(data.copyOf()))
        return true
    }

    private class Outgoing(val packets: List<ByteArray>, val startedAt: Long, val fixture: Boolean, val hello: Boolean) {
        var index = 0
        val largest = packets.maxOf { it.size }
    }

    private var ownLimit = ValueSize.forMtu(mtu)
    private var advertised = 0
    private var peerLimit = ValueSize.BASELINE

    /** Largest value for the next transfer after HELLO: what both ends can carry. */
    val sendLimit: Int get() = minOf(ownLimit, peerLimit)
    private val assembler = Assembly()
    private val acknowledgments = ArrayDeque<Int>()
    private var transferId = 0
    private var outgoing: Outgoing? = null
    private var writing = false
    private var helloSubmitted = false
    private var helloSent = false
    private var queuedFixture: LabFixture? = null
    private var waitingNumber: Int? = null
    private var waitingSince = 0L
    private var fixtureSubmitted = false
    private var ingressWindow = clock()
    private var ingressFixtures = 0

    var peer: UUID? = null
        private set
    val ready: Boolean get() = helloSent && peer != null

    fun queue(fixture: LabFixture): Boolean {
        if (onMesh != null || !ready || waitingNumber != null) return false
        waitingNumber = fixture.number
        waitingSince = clock()
        fixtureSubmitted = false
        queuedFixture = fixture
        return true
    }

    /**
     * Applies a later MTU report. A transfer already split keeps its packet sizes, and a larger limit
     * applies from the next one. False means the limit fell below what HELLO advertised or below the
     * transfer in progress, so the connection must close.
     */
    fun updateMtu(mtu: Int): Boolean {
        val limit = ValueSize.forMtu(mtu)
        if (limit < advertised || limit < (outgoing?.largest ?: 0)) return false
        ownLimit = limit
        return true
    }

    fun nextPacket(): ByteArray? {
        if (writing) return null
        val active = outgoing ?: run {
            val frame = when {
                !helloSent -> LabFrame.Hello(local, ownLimit, profile).also { advertised = ownLimit }
                meshQueue.isNotEmpty() -> meshQueue.removeFirst()
                acknowledgments.isNotEmpty() -> LabFrame.Accepted(acknowledgments.removeFirst())
                else -> LabFrame.Payload(queuedFixture?.also { queuedFixture = null } ?: return null)
            }
            val limit = if (frame is LabFrame.Hello) ValueSize.BASELINE else sendLimit
            Outgoing(
                Chunks.split(LabWire.encode(frame), ++transferId, limit),
                clock(), frame is LabFrame.Payload, frame is LabFrame.Hello,
            )
                .also { outgoing = it }
        }
        writing = true
        if (active.index == active.packets.lastIndex) {
            if (active.fixture) fixtureSubmitted = true
            if (active.hello) helloSubmitted = true
        }
        return active.packets[active.index]
    }

    fun packetSent() {
        val active = checkNotNull(outgoing)
        check(writing)
        writing = false
        if (++active.index == active.packets.size) {
            outgoing = null
            if (active.hello) {
                helloSent = true
                if (onMesh != null && !greeted) meshGreetingBy = clock() + 12_000
            }
        }
    }

    fun expired(): Boolean {
        val now = clock()
        return meshGreetingBy?.let { now >= it } == true || assembler.expired(now) || outgoing?.let { now - it.startedAt >= 30_000 } == true ||
            (waitingNumber != null && now - waitingSince >= 30_000)
    }

    /** False means the connection must close without accepting this frame. */
    fun receive(packet: ByteArray): Boolean {
        val now = clock()
        return when (val result = assembler.push(packet, now)) {
            AssemblyResult.Invalid -> false
            AssemblyResult.Pending -> true
            is AssemblyResult.Complete -> when (val frame = LabWire.decode(result.bytes)) {
                is LabFrame.Hello -> {
                    if (frame.profile != profile || peer != null || frame.session == local) return false
                    peer = frame.session
                    peerLimit = frame.maxValue
                    true
                }
                is LabFrame.Mesh -> {
                    val callback = onMesh ?: return false
                    if (peer == null || !helloSubmitted || !allowFixture(now)) return false
                    if (!greeted) {
                        if (meshGreetingBy?.let { now >= it } == true || MeshWire.decode(frame.data) !is MeshFrame.Hello) {
                            return false
                        }
                        greeted = true
                        meshGreetingBy = null
                    }
                    callback(frame.data)
                    true
                }
                is LabFrame.Payload -> {
                    if (onMesh != null) return false
                    val sender = peer ?: return false
                    if (!helloSubmitted || acknowledgments.size >= 8 || !allowFixture(now)) return false
                    when (ledger.accept(sender, frame.fixture)) {
                        FixtureLedger.Result.NEW -> received(frame.fixture)
                        FixtureLedger.Result.DUPLICATE -> Unit
                        FixtureLedger.Result.CONFLICT -> return false
                    }
                    acknowledgments.addLast(frame.fixture.number)
                    true
                }
                is LabFrame.Accepted -> {
                    if (onMesh != null || peer == null) return false
                    if (waitingNumber == frame.number && fixtureSubmitted) {
                        waitingNumber = null
                        accepted(frame.number, now - waitingSince)
                    }
                    true
                }
                LabFrame.Error, null -> false
            }
        }
    }

    private fun allowFixture(now: Long): Boolean {
        if (now - ingressWindow >= 10_000) {
            ingressWindow = now
            ingressFixtures = 0
        }
        return ++ingressFixtures <= 24
    }
}
