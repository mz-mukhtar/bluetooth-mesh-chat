package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.offlinemesh.core.Box
import org.offlinemesh.core.Limits
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/**
 * Load and scale runs, off by default: `./gradlew :app:testDebugUnitTest -Pstress --tests '*StressTest'`.
 * Times ending in "sim" are simulated; "real" is wall-clock time on the workstation. Node counts are
 * a software experiment and say nothing about Bluetooth capacity.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class StressTest {
    @Before fun onlyWhenAsked() = assumeTrue(System.getProperty("mesh.stress") == "true")

    private val samples = listOf(
        "plain ascii", "ሰላም ከአዲስ አበባ", "مرحبا بالعالم", "emoji 👩🏽‍🚀🔥👋", "first line\nsecond line\n\nfourth",
        "x".repeat(Limits.TEXT - 16),
    )

    /** A connected graph with at most four links per node. */
    private fun Sim.shape(name: String, size: Int, random: Random) {
        when (name) {
            "line" -> line()
            "ring" -> ring()
            "tree" -> tree()
            "mesh" -> {
                tree(2)
                repeat(size / 2) {
                    val a = random.nextInt(size)
                    val b = random.nextInt(size)
                    if (a != b && !linked(a, b) && degree(a) < 4 && degree(b) < 4) connect(a, b)
                }
            }
        }
    }

    /** Pairs at most [Limits.LINKS] links apart in the current graph. */
    private fun Sim.pairs(size: Int, count: Int, random: Random): List<Pair<Int, Int>> {
        val reachable = (0 until size).map { start ->
            var frontier = setOf(start)
            val seen = mutableSetOf(start)
            repeat(Limits.LINKS) {
                frontier = frontier.flatMap { node -> (0 until size).filter { linked(node, it) && it !in seen } }.toSet()
                seen += frontier
            }
            seen - start
        }
        return List(count) {
            val from = random.nextInt(size)
            from to reachable[from].random(random)
        }.distinct()
    }

    private fun report(line: String) {
        println(line)
        File("build/stress-results.txt").appendText(line + "\n")
    }

    private fun workload(
        label: String, size: Int, shape: String, messages: Int, everySeconds: Int,
        loss: Double = 0.0, churn: Boolean = false, seed: Int = 11,
    ) {
        val started = System.currentTimeMillis()
        val random = Random(seed)
        val sim = Sim(size, seed = seed)
        sim.shape(shape, size, random)
        val pairs = sim.pairs(size, minOf(size * 2, 120), random)
        pairs.map { minOf(it.first, it.second) to maxOf(it.first, it.second) }.distinct()
            .forEach { sim.introduce(it.first, it.second) }
        sim.loss = loss
        var next = 0
        var steps = 0
        var peakRows = 0
        var cut: Pair<Int, Int>? = null
        var bursts = 0
        val limit = messages * everySeconds + 7_200
        var idle = 0
        var lastArrived = -1
        while (steps < limit) {
            if (next < messages && steps % everySeconds == 0) {
                // One in fifty arrives as a burst of simultaneous, two-way sends.
                val batch = if (next % 50 == 49) minOf(5, messages - next) else 1
                if (batch > 1) bursts++
                repeat(batch) {
                    val (from, to) = pairs[random.nextInt(pairs.size)]
                    val (a, b) = if (next % 2 == 0) from to to else to to from
                    sim.send(a, b, "$next ${samples[next % samples.size]}")
                    next++
                }
            }
            if (churn && steps % 120 == 0) {
                cut?.let { sim.connect(it.first, it.second) }
                cut = null
                val a = random.nextInt(size)
                val b = (0 until size).filter { sim.linked(a, it) }.randomOrNull(random)
                if (b != null && steps < messages * everySeconds) {
                    sim.disconnect(a, b)
                    cut = a to b
                }
            }
            sim.step()
            steps++
            if (steps % 300 == 0) {
                peakRows = maxOf(peakRows, sim.net.all.maxOf { it.workspace.router.entries.size })
                if (next >= messages) {
                    val arrived = sim.arrived()
                    idle = if (arrived == lastArrived) idle + 1 else 0
                    lastArrived = arrived
                    if (arrived == sim.sent.size && sim.confirmed().size == arrived || idle >= 6) break
                }
            }
        }
        val (median, p95) = sim.latency()
        val confirmed = sim.confirmed().size
        val runtime = Runtime.getRuntime()
        System.gc()
        val heap = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576
        val waiting = sim.net.all.sumOf { phone -> phone.workspace.router.entries.count { it.pending && it.box == Box.OUT } }
        report("| $label | $size | $shape | $messages | ${sim.sent.size} | ${sim.refused} | ${sim.arrived()} | " +
            "${sim.sent.size - sim.arrived()} | $confirmed | ${sim.duplicates()} | ${sim.falselyConfirmed()} | " +
            "$median/$p95 | $steps | ${sim.frames} | $peakRows | $waiting | " +
            "${(System.currentTimeMillis() - started) / 1000} | $heap |")
        assertEquals("duplicate deliveries", 0, sim.duplicates())
        assertEquals("false receipts", 0, sim.falselyConfirmed())
        assertTrue("delivered ${sim.arrived()} of ${sim.sent.size}", sim.arrived() >= sim.sent.size * 95 / 100)
        sim.net.all.forEach { it.db.close() }
    }

    @Test fun a_scaling() {
        report("\n| run | nodes | shape | planned | accepted | refused | arrived | not arrived | receipted | dup | false | latency med/p95 s sim | steps s sim | frames | peak rows | still queued | real s | heap MB |")
        report("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        workload("scale", 2, "line", 100, 5)
        workload("scale", 3, "line", 100, 5)
        workload("scale", 5, "ring", 100, 5)
        workload("scale", 10, "tree", 100, 3)
        workload("scale", 25, "mesh", 100, 2)
        workload("scale", 50, "mesh", 100, 2)
        workload("scale", 100, "mesh", 100, 2)
    }

    @Test fun b_conditions() {
        workload("lossy 10%", 10, "mesh", 200, 5, loss = 0.10)
        workload("lossy 30%", 10, "mesh", 200, 5, loss = 0.30)
        workload("changing links", 10, "mesh", 300, 4, churn = true)
        workload("changing links", 25, "mesh", 300, 3, churn = true)
        workload("long chain", 7, "line", 100, 10)
    }

    @Test fun c_thousand() {
        workload("1k", 2, "line", 1_000, 5)
        workload("1k", 5, "ring", 1_000, 4)
        workload("1k", 25, "mesh", 1_000, 2)
    }

    @Test fun d_tenThousand() = workload("10k", 50, "mesh", 10_000, 1)
}
