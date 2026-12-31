package org.offlinemesh.chat

import org.offlinemesh.core.FixtureKind
import org.offlinemesh.core.LabFixture
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.Transport
import org.offlinemesh.core.TransportEvent

/** Android side of a lab session, behind an interface so lifecycle and failure paths run on the JVM. */
internal interface LabPlatform {
    fun blocker(): String?

    /** May throw [SecurityException] or [IllegalStateException] when Android refuses. */
    fun enterForeground()

    /** Leaves the foreground, if entered, and stops the service. */
    fun endService()
    fun watchRadio()

    /** Safe to call when not watching. */
    fun unwatchRadio()
    fun openSession(fatal: (String) -> Unit): Transport

    /** Safe to call when no session is open. */
    fun closeSession()
    fun readyPeers(): Map<PeerHandle, TransportEvent.PeerReady>
    fun post(task: Runnable, delayMs: Long)
    fun cancel(task: Runnable)
    fun elapsedMs(): Long
    fun uptimeMs(): Long
    fun screenOffAndLocked(): Boolean
    fun holdWakeLock(limitMs: Long)

    /** Safe to call when no wake lock is held. */
    fun releaseWakeLock()
    fun note(text: String)
    fun showLockRun(text: String?)
}

/** Owns one user-started lab session and its locked test. Call on a single thread. */
internal class LabController(private val platform: LabPlatform) {
    private var transport: Transport? = null
    val isRunning: Boolean get() = transport != null
    private var ending = false
    private var generation = 0
    private var fixtureNumber = 0
    private var test: LockTest? = null

    private val monitor = object : Runnable {
        override fun run() {
            if (transport == null) return
            val blocker = platform.blocker()
            if (blocker != null) halt(blocker) else platform.post(this, MONITOR_MS)
        }
    }
    private val slotTimer = Runnable { runSlots() }
    private val drained = Runnable { endTest("Locked test finished") }

    fun start() {
        if (transport != null) return
        ending = false
        platform.blocker()?.let { return halt(it) }
        try {
            platform.enterForeground()
        } catch (_: SecurityException) {
            return halt("Android declined the foreground service permissions")
        } catch (_: IllegalStateException) {
            return halt("Open the lab before enabling Bluetooth")
        }
        fixtureNumber = 0
        platform.watchRadio()
        val run = ++generation
        val opened = platform.openSession { reason ->
            if (generation == run) halt(reason)
        }
        if (ending) {
            opened.stop()
            return
        }
        transport = opened
        opened.start()
        // start() reports failures by calling halt before it returns.
        if (transport === opened) platform.post(monitor, MONITOR_MS)
    }

    fun halt(reason: String?) {
        if (ending) return
        ending = true
        reason?.let(platform::note)
        release()
        platform.endService()
    }

    /** Idempotent cleanup of the radio, timers, receiver and wake lock. */
    fun release() {
        generation++
        endTest("Locked test ended · lab stopped")
        platform.cancel(monitor)
        platform.unwatchRadio()
        val adapter = transport
        transport = null
        adapter?.stop()
        platform.closeSession()
    }

    /** The adapter left the on state. Its GATT server, scan and advertisement cannot be reused. */
    fun radioUnavailable() {
        if (transport != null) halt("Bluetooth turned off")
    }

    fun send(peer: PeerHandle, kind: FixtureKind) {
        val sender = transport ?: return platform.endService()
        val number = ++fixtureNumber
        platform.note("Tx attempt #$number · ${kind.label} · ${kind.size} B")
        if (!sender.send(peer, LabFixture(number, kind))) {
            platform.note("Tx #$number skipped · peer unavailable or awaiting lab acceptance")
        }
    }

    /** A null [peer] arms for the next peer that becomes ready. */
    fun arm(peer: PeerHandle?, mode: LockMode) {
        if (transport == null) return platform.endService()
        if (test != null) return
        val peers = platform.readyPeers()
        val selected = peers[peer]
        val stale = if (peer == null) peers.isNotEmpty() else selected == null
        if (stale) {
            platform.note("Could not arm · peer state changed")
            return
        }
        if (mode == LockMode.ASSISTED) platform.holdWakeLock(LockTest.WAKE_LIMIT_MS)
        test = LockTest(mode, selected?.session, platform.elapsedMs(), platform.uptimeMs())
        val message = "Locked test armed (${mode.label}) for ${selected?.alias ?: "next ready peer"}" +
            " · five slots over 10 min"
        platform.showLockRun(message)
        platform.note(message)
        platform.post(slotTimer, LockTest.SLOT_MS)
    }

    fun cancelTest() {
        if (transport == null) return platform.endService()
        endTest("Locked test cancelled")
    }

    private fun runSlots() {
        val run = test ?: return
        val outcomes = run.due(platform.elapsedMs(), platform.screenOffAndLocked(), platform.readyPeers().values)
        val asleep = run.asleepMs(platform.elapsedMs(), platform.uptimeMs()) / 1_000
        val timing = "${run.mode.label} · CPU asleep ${asleep}s since arming"
        for (outcome in outcomes) {
            val slot = "Locked slot ${outcome.slot}"
            when (outcome) {
                is LockTest.Outcome.Missed ->
                    platform.note("$slot missed · timer ran ${outcome.lateMs / 1_000}s late · $timing")
                is LockTest.Outcome.Skipped -> platform.note("$slot skipped · ${outcome.reason} · $timing")
                is LockTest.Outcome.Send -> {
                    platform.note("$slot · screen off and device locked · $timing")
                    send(outcome.peer, FixtureKind.MULTI_FRAGMENT)
                }
            }
        }
        // A send can fail fatally and halt the session. Do not schedule anything for an ended run.
        if (test !== run) return
        val next = run.nextDelayMs(platform.elapsedMs())
        when {
            next != null -> platform.post(slotTimer, next)
            outcomes.any { it is LockTest.Outcome.Send } -> platform.post(drained, LockTest.DRAIN_MS)
            else -> endTest("Locked test finished")
        }
    }

    private fun endTest(reason: String) {
        val run = test ?: return
        test = null
        platform.cancel(slotTimer)
        platform.cancel(drained)
        if (run.mode == LockMode.ASSISTED) platform.releaseWakeLock()
        platform.showLockRun(null)
        platform.note(reason)
    }

    companion object {
        const val MONITOR_MS = 2_000L
    }
}
