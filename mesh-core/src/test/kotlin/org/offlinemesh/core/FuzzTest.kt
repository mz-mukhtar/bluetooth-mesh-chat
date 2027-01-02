package org.offlinemesh.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Seeded mutations of valid bytes and plain noise. Radio parsers must reject, never throw. */
class FuzzTest {
    private fun id(seed: Int, size: Int = 32) = Id(ByteArray(size) { seed.toByte() })

    private fun mutations(seeds: List<ByteArray>, random: Random, maxNoise: Int) = sequence {
        repeat(CASES) {
            val base = seeds[random.nextInt(seeds.size)]
            yield(when (random.nextInt(6)) {
                0 -> random.nextBytes(random.nextInt(maxNoise))
                1 -> base.copyOf(random.nextInt(base.size + 1))
                2 -> base + random.nextBytes(1 + random.nextInt(16))
                3 -> base.clone().also { it[random.nextInt(it.size)] = random.nextInt().toByte() }
                4 -> base.clone().also { out ->
                    val at = random.nextInt(maxOf(1, out.size - 4))
                    // Extreme lengths and counts.
                    val value = listOf(0, -1, 127, -128).random(random).toByte()
                    for (i in at until minOf(out.size, at + 1 + random.nextInt(4))) out[i] = value
                }
                else -> seeds[random.nextInt(seeds.size)].let { other ->
                    base.copyOf(random.nextInt(base.size + 1)) + other.copyOfRange(random.nextInt(other.size), other.size)
                }
            })
        }
    }

    private val envelope = Envelope(
        Header(Profile.SECURE, Kind.TEXT, id(1, 16), id(2), id(3), 1_000_000), id(4, 200), id(5, 64),
    )

    private val frames = listOf(
        MeshFrame.Hello(id(6), true), MeshFrame.Offer(id(1, 16), id(2), 1), MeshFrame.Request(id(1, 16)),
        MeshFrame.Transfer(envelope, 1, 0), MeshFrame.Commit(id(1, 16), id(2)), MeshFrame.Reject(id(1, 16)),
        MeshFrame.Report(ByteArray(100) { 7 }), MeshFrame.PublicOffer(id(1, 16), id(2, 16)),
        MeshFrame.PublicRequest(id(1, 16)), MeshFrame.PublicItem(1, ByteArray(300) { 9 }),
    ).map { MeshWire.encode(it) }

    @Test fun meshFramesNeverThrowAndHaveOneEncoding() {
        var accepted = 0
        for (bytes in mutations(frames, Random(1), 2400)) {
            val frame = MeshWire.decode(bytes) ?: continue
            accepted++
            assertArrayEquals(bytes, MeshWire.encode(frame))
        }
        assertTrue(accepted in 1 until CASES)
    }

    @Test fun envelopesNeverThrowAndHaveOneEncoding() {
        for (bytes in mutations(listOf(envelope.encode()), Random(2), 2300)) {
            val decoded = Envelope.decode(bytes) ?: continue
            assertArrayEquals(bytes, decoded.encode())
        }
    }

    @Test fun linkFramesAndFragmentsNeverThrow() {
        val wire = listOf(
            LabWire.encode(LabFrame.Hello(java.util.UUID(1, 2), 185, Profile.SECURE)),
            LabWire.encode(LabFrame.Mesh(ByteArray(900) { 3 })), LabWire.encode(LabFrame.Accepted(4)),
            LabWire.encode(LabFrame.Error),
        )
        for (bytes in mutations(wire, Random(3), 4200)) LabWire.decode(bytes)
        val random = Random(4)
        val packets = Chunks.split(ByteArray(3000) { it.toByte() }, 1, 185)
        var assembly = Assembly()
        var now = 0L
        for (bytes in mutations(packets, random, 520)) {
            val packet = if (random.nextInt(3) == 0) packets[random.nextInt(packets.size)] else bytes
            val result = assembly.push(packet, ++now)
            if (result is AssemblyResult.Complete) assertTrue(result.bytes.size <= LabWire.MAX_FRAME)
            if (result == AssemblyResult.Invalid || result is AssemblyResult.Complete) assembly = Assembly()
        }
    }

    @Test fun topologyReportsNeverThrowAndForgeriesAreRefused() {
        val report = Topology.encode(
            TopologyReport(id(8), 1, 1_000_000, true, 1, listOf(ReportedPeer(id(9, 8), false))),
        ) { ByteArray(64) { 1 } }
        val topology = Topology { _, _, _ -> false }
        var now = 0L
        for (bytes in mutations(listOf(report), Random(5), 200)) {
            now += 30_000
            assertNull(topology.accept(id(1), id(2, 8), bytes, 1_000_000, now))
        }
        assertTrue(topology.snapshot(now).isEmpty())
    }

    private companion object { const val CASES = 10_000 }
}
