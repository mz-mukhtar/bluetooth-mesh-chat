package org.offlinemesh.chat

import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.FixtureKind
import org.offlinemesh.core.LabFixture
import org.offlinemesh.core.LinkRole
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.Transport
import org.offlinemesh.core.TransportEvent
import java.util.UUID

class LabControllerTest {
    private class FakeTransport(private val onStart: () -> Unit) : Transport {
        var starts = 0
        var stops = 0
        val sent = mutableListOf<Pair<PeerHandle, LabFixture>>()
        var onSend = {}

        override fun start() {
            starts++
            onStart()
        }

        override fun stop() {
            stops++
        }

        override fun send(peer: PeerHandle, fixture: LabFixture): Boolean {
            sent.add(peer to fixture)
            onSend()
            return true
        }
    }

    /** Tasks are timed on uptime, as Handler.postDelayed is. */
    private class FakePlatform : LabPlatform {
        var blocked: String? = null
        var refusal: RuntimeException? = null
        var startFailure: String? = null
        var fatal: (String) -> Unit = {}
        var elapsed = 0L
        var uptime = 0L
        var locked = true
        var foregrounds = 0
        var ends = 0
        var watching = false
        var sessionOpen = false
        var wakeLimit: Long? = null
        var lockRun: String? = null
        val peers = linkedMapOf<PeerHandle, TransportEvent.PeerReady>()
        val notes = mutableListOf<String>()
        val transports = mutableListOf<FakeTransport>()
        val tasks = mutableListOf<Pair<Long, Runnable>>()

        val transport get() = transports.last()

        fun ready(handle: Int, session: UUID) {
            peers[PeerHandle(handle)] = TransportEvent.PeerReady(PeerHandle(handle), session, LinkRole.CENTRAL, 185, 180)
        }

        fun lose(handle: Int) {
            peers.remove(PeerHandle(handle))
        }

        fun awake(ms: Long) {
            val end = uptime + ms
            while (true) {
                val next = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
                tasks.remove(next)
                elapsed += next.first - uptime
                uptime = next.first
                next.second.run()
            }
            elapsed += end - uptime
            uptime = end
        }

        fun asleep(ms: Long) {
            elapsed += ms
        }

        override fun blocker() = blocked

        override fun enterForeground() {
            refusal?.let { throw it }
            foregrounds++
        }

        override fun endService() {
            ends++
        }

        override fun watchRadio() {
            watching = true
        }

        override fun unwatchRadio() {
            watching = false
        }

        override fun openSession(fatal: (String) -> Unit): Transport {
            sessionOpen = true
            this.fatal = fatal
            val failure = startFailure
            return FakeTransport { failure?.let(fatal) }.also(transports::add)
        }

        override fun closeSession() {
            sessionOpen = false
            peers.clear()
        }

        override fun readyPeers() = peers

        override fun post(task: Runnable, delayMs: Long) {
            tasks.add(uptime + delayMs to task)
        }

        override fun cancel(task: Runnable) {
            tasks.removeAll { it.second === task }
        }

        override fun elapsedMs() = elapsed

        override fun uptimeMs() = uptime

        override fun screenOffAndLocked() = locked

        override fun holdWakeLock(limitMs: Long) {
            wakeLimit = limitMs
        }

        override fun releaseWakeLock() {
            wakeLimit = null
        }

        override fun note(text: String) {
            notes.add(text)
        }

        override fun showLockRun(text: String?) {
            lockRun = text
        }
    }

    private val platform = FakePlatform()
    private val controller = LabController(platform)
    private val peerSession = UUID(2, 2)

    private fun startWithPeer(mode: LockMode) {
        controller.start()
        platform.ready(1, peerSession)
        controller.arm(PeerHandle(1), mode)
    }

    private fun targets() = platform.transport.sent.map { it.first.value }

    private fun noted(text: String) = platform.notes.count { text in it }

    private fun assertFullyReleased() {
        assertFalse(platform.watching)
        assertFalse(platform.sessionOpen)
        assertNull(platform.wakeLimit)
        assertNull(platform.lockRun)
        assertTrue(platform.tasks.isEmpty())
    }

    @Test
    fun startEntersForegroundBeforeOpeningTheRadioOnce() {
        controller.start()
        controller.start()
        assertEquals(1, platform.foregrounds)
        assertEquals(1, platform.transports.size)
        assertEquals(1, platform.transport.starts)
        assertTrue(platform.watching)
        assertEquals(0, platform.ends)
    }

    @Test
    fun obsoleteFailureCannotStopTheNewSession() {
        controller.start()
        val oldFailure = platform.fatal
        controller.halt("Stopped by user")
        controller.start()
        oldFailure("Old callback")
        assertTrue(controller.isRunning)
        assertEquals(1, platform.transport.starts)
        assertEquals(1, platform.ends)
        assertEquals(0, noted("Old callback"))
    }

    @Test
    fun repeatedStopDoesNotEndTheServiceAgain() {
        controller.start()
        controller.halt("Stopped by user")
        controller.halt("Stopped by user")
        assertEquals(1, platform.ends)
        assertEquals(1, platform.transport.stops)
        assertFalse(controller.isRunning)
    }

    @Test
    fun blockedStartStopsTheServiceWithoutForegroundOrRadio() {
        platform.blocked = "Bluetooth is off"
        controller.start()
        assertEquals(0, platform.foregrounds)
        assertTrue(platform.transports.isEmpty())
        assertEquals(1, platform.ends)
        assertEquals(listOf("Bluetooth is off"), platform.notes)
        assertFullyReleased()
    }

    @Test
    fun refusedForegroundStopsCleanly() {
        for (refusal in listOf(SecurityException(), IllegalStateException())) {
            platform.refusal = refusal
            controller.start()
            assertTrue(platform.transports.isEmpty())
            assertFullyReleased()
        }
        assertEquals(2, platform.ends)
        assertEquals(2, platform.notes.size)
    }

    @Test
    fun failureDuringTransportStartLeavesNothingRunning() {
        platform.startFailure = "Could not register the GATT server"
        controller.start()
        assertEquals(1, platform.transport.stops)
        assertEquals(1, platform.ends)
        assertFullyReleased()
        platform.startFailure = null
        controller.start()
        assertEquals(2, platform.transports.size)
        assertTrue(platform.watching)
    }

    @Test
    fun radioOffStopsTheSessionAndReleasesTheWakeLock() {
        startWithPeer(LockMode.ASSISTED)
        controller.radioUnavailable()
        controller.radioUnavailable()
        controller.release()
        assertEquals(1, platform.transport.stops)
        assertEquals(1, platform.ends)
        assertEquals(1, noted("Bluetooth turned off"))
        assertFullyReleased()
    }

    @Test
    fun laterBlockerStopsTheSession() {
        controller.start()
        platform.awake(2_000)
        assertEquals(0, platform.ends)
        platform.blocked = "Enable lab notifications so Stop is always visible"
        platform.awake(2_000)
        assertEquals(1, platform.transport.stops)
        assertEquals(1, platform.ends)
        assertFullyReleased()
    }

    @Test
    fun commandsWithoutASessionStopTheServiceAndTakeNoWakeLock() {
        controller.send(PeerHandle(1), FixtureKind.ASCII)
        controller.arm(null, LockMode.ASSISTED)
        controller.cancelTest()
        assertEquals(3, platform.ends)
        assertNull(platform.wakeLimit)
        assertTrue(platform.tasks.isEmpty())
    }

    @Test
    fun fixtureNumbersRestartWithEachSession() {
        controller.start()
        controller.send(PeerHandle(1), FixtureKind.ASCII)
        controller.send(PeerHandle(1), FixtureKind.ASCII)
        assertEquals(listOf(1, 2), platform.transport.sent.map { it.second.number })
        controller.halt("Stopped by user")
        controller.start()
        controller.send(PeerHandle(1), FixtureKind.ASCII)
        assertEquals(listOf(1), platform.transport.sent.map { it.second.number })
    }

    @Test
    fun laterSlotsUseTheReplacementLinkOfTheSamePeer() {
        startWithPeer(LockMode.NATURAL)
        platform.awake(120_000)
        platform.lose(1)
        platform.ready(7, peerSession)
        platform.awake(120_000)
        assertEquals(listOf(1, 7), targets())
        assertTrue(platform.transport.sent.all { it.second.kind == FixtureKind.MULTI_FRAGMENT })
    }

    @Test
    fun slotIsSkippedWhileThePeerIsAwayAndResumesAfterReconnect() {
        startWithPeer(LockMode.NATURAL)
        platform.lose(1)
        platform.ready(2, UUID(3, 3))
        platform.awake(120_000)
        assertTrue(targets().isEmpty())
        assertEquals(1, noted("Locked slot 1 skipped · no ready link to the selected peer"))
        platform.ready(9, peerSession)
        platform.awake(120_000)
        assertEquals(listOf(9), targets())
    }

    @Test
    fun runArmedForNextPeerKeepsTheFirstSessionItSees() {
        controller.start()
        controller.arm(null, LockMode.NATURAL)
        platform.awake(120_000)
        platform.ready(3, peerSession)
        platform.awake(120_000)
        platform.lose(3)
        platform.ready(4, UUID(3, 3))
        platform.awake(120_000)
        platform.ready(5, peerSession)
        platform.awake(120_000)
        assertEquals(listOf(3, 5), targets())
    }

    @Test
    fun armingRejectsAStaleLink() {
        controller.start()
        controller.arm(PeerHandle(1), LockMode.ASSISTED)
        platform.ready(2, peerSession)
        controller.arm(null, LockMode.ASSISTED)
        assertEquals(2, noted("Could not arm"))
        assertNull(platform.wakeLimit)
        assertNull(platform.lockRun)
    }

    @Test
    fun naturalSleepNeverHoldsAWakeLockAndReportsLateTimersAsMissed() {
        startWithPeer(LockMode.NATURAL)
        assertNull(platform.wakeLimit)
        platform.asleep(600_000)
        platform.awake(120_000)
        assertTrue(targets().isEmpty())
        assertEquals(5, noted("missed · timer ran"))
        assertEquals(5, noted("natural sleep · CPU asleep 600s"))
        assertEquals(1, noted("Locked test finished"))
        assertNull(platform.lockRun)
    }

    @Test
    fun overdueSlotsAreReportedTogetherAndTheScheduleContinues() {
        startWithPeer(LockMode.NATURAL)
        platform.asleep(170_000)
        platform.awake(120_000)
        assertEquals(2, noted("missed"))
        assertTrue(targets().isEmpty())
        platform.awake(70_000)
        assertEquals(listOf(1), targets())
        assertEquals(1, noted("Locked slot 3 · screen off and device locked"))
    }

    @Test
    fun shortDelayWithinTheAllowanceStillSends() {
        startWithPeer(LockMode.NATURAL)
        platform.asleep(45_000)
        platform.awake(120_000)
        assertEquals(listOf(1), targets())
    }

    @Test
    fun awakeOrUnlockedPhoneSkipsTheSlot() {
        startWithPeer(LockMode.NATURAL)
        platform.locked = false
        platform.awake(120_000)
        assertTrue(targets().isEmpty())
        assertEquals(1, noted("skipped · phone was awake or unlocked"))
    }

    @Test
    fun assistedRunHoldsABoundedWakeLockUntilTheLastFixtureDrains() {
        startWithPeer(LockMode.ASSISTED)
        assertEquals(710_000L, platform.wakeLimit)
        assertTrue(platform.lockRun!!.contains("wake-lock assisted"))
        platform.awake(600_000)
        assertEquals(5, targets().size)
        assertNotNull(platform.wakeLimit)
        platform.awake(34_999)
        assertNotNull(platform.wakeLimit)
        platform.awake(1)
        assertNull(platform.wakeLimit)
        assertNull(platform.lockRun)
        assertEquals(1, noted("Locked test finished"))
    }

    @Test
    fun fatalFailureDuringASlotSendLeavesNoTimerBehind() {
        startWithPeer(LockMode.ASSISTED)
        platform.transport.onSend = { platform.fatal("Bluetooth is no longer available") }
        platform.awake(120_000)
        assertEquals(1, platform.transport.stops)
        assertFullyReleased()
    }

    @Test
    fun cancelAndUserStopReleaseTheWakeLockAndTimers() {
        startWithPeer(LockMode.ASSISTED)
        controller.cancelTest()
        assertNull(platform.wakeLimit)
        platform.awake(600_000)
        assertTrue(targets().isEmpty())

        controller.arm(PeerHandle(1), LockMode.ASSISTED)
        assertNotNull(platform.wakeLimit)
        controller.halt("Stopped by user")
        assertFullyReleased()
    }
}
