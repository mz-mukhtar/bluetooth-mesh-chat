package org.offlinemesh.chat

import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.TransportEvent
import java.util.UUID

/** How a locked run is timed. Only [ASSISTED] holds a wake lock. */
internal enum class LockMode(val label: String) {
    NATURAL("natural sleep"),
    ASSISTED("wake-lock assisted"),
}

/**
 * Slot schedule for one armed locked test. The target is the peer's session UUID, so a slot uses
 * whichever link to that peer is ready when it runs. Times are milliseconds from two clocks:
 * elapsed time includes CPU sleep and uptime does not.
 */
internal class LockTest(
    val mode: LockMode,
    private var target: UUID?,
    private val armedElapsed: Long,
    private val armedUptime: Long,
) {
    sealed interface Outcome {
        val slot: Int

        data class Missed(override val slot: Int, val lateMs: Long) : Outcome
        data class Skipped(override val slot: Int, val reason: String) : Outcome
        data class Send(override val slot: Int, val peer: PeerHandle) : Outcome
    }

    private var slot = 1

    /** Evaluates every slot due by [elapsed]. A run armed without a target takes the first ready peer. */
    fun due(elapsed: Long, offAndLocked: Boolean, ready: Collection<TransportEvent.PeerReady>): List<Outcome> {
        if (target == null) target = ready.firstOrNull()?.session
        val link = ready.firstOrNull { it.session == target }
        val outcomes = mutableListOf<Outcome>()
        while (slot <= SLOTS && elapsed - armedElapsed >= slot * SLOT_MS) {
            val late = elapsed - armedElapsed - slot * SLOT_MS
            outcomes += when {
                late > LATE_MS -> Outcome.Missed(slot, late)
                !offAndLocked -> Outcome.Skipped(slot, "phone was awake or unlocked")
                link == null -> Outcome.Skipped(slot, "no ready link to the selected peer")
                else -> Outcome.Send(slot, link.peer)
            }
            slot++
        }
        return outcomes
    }

    /** Null once every slot has been evaluated. */
    fun nextDelayMs(elapsed: Long): Long? =
        if (slot > SLOTS) null else (armedElapsed + slot * SLOT_MS - elapsed).coerceAtLeast(0)

    fun asleepMs(elapsed: Long, uptime: Long): Long =
        ((elapsed - armedElapsed) - (uptime - armedUptime)).coerceAtLeast(0)

    companion object {
        const val SLOTS = 5
        const val SLOT_MS = 120_000L
        const val LATE_MS = 45_000L

        /** Gives the last fixture its 30 s acceptance limit before the run ends. */
        const val DRAIN_MS = 35_000L

        /** Upper bound on the assisted wake lock, 11 min 50 s. Normal runs release it earlier. */
        const val WAKE_LIMIT_MS = SLOTS * SLOT_MS + LATE_MS + DRAIN_MS + 30_000L
    }
}
