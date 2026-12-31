package org.offlinemesh.chat

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import org.offlinemesh.chat.ble.BleTransport
import org.offlinemesh.core.FixtureKind
import org.offlinemesh.core.LabFixture
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.Transport
import java.util.UUID

internal class LabService : Service() {
    private data class LockRun(val started: Long, var peer: PeerHandle?, var slot: Int = 1)
    private val handler = Handler(Looper.getMainLooper())
    private var transport: Transport? = null
    private var fixtureNumber = 0
    private var lockRun: LockRun? = null

    private val monitor = object : Runnable {
        override fun run() {
            if (transport == null) return
            val blocker = inspectLabAccess(this@LabService).blocker
            if (blocker != null) {
                halt(blocker)
                return
            }
            handler.postDelayed(this, 2_000)
        }
    }

    private val testSlot = Runnable { runTestSlot() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (transport == null) startLab()
            STOP -> halt("Stopped by user")
            SEND -> {
                val peer = readPeer(intent)
                val kind = FixtureKind.entries.getOrNull(intent.getIntExtra(KIND, -1))
                if (peer != null && kind != null) send(peer, kind)
            }
            ARM -> arm(readPeer(intent))
            CANCEL -> cancelRun("Locked test cancelled")
            else -> halt(null)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startLab() {
        val blocker = inspectLabAccess(this).blocker
        if (blocker != null) {
            halt(blocker)
            return
        }
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (_: SecurityException) {
            halt("Android declined the foreground service permissions")
            return
        } catch (_: IllegalStateException) {
            halt("Open the lab before enabling Bluetooth")
            return
        }
        val session = UUID.randomUUID()
        LabConsole.start(session.toString().take(8))
        fixtureNumber = 0
        transport = BleTransport(this, session, { event ->
            LabConsole.onEvent(event, isScreenOffAndLocked())
        }, ::halt)
        transport?.start()
        if (transport != null) handler.postDelayed(monitor, 2_000)
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(LAB_CHANNEL, "Bluetooth lab activity", NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LabService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, LAB_CHANNEL)
            .setSmallIcon(R.drawable.ic_ble_lab)
            .setContentTitle("Bluetooth lab active")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    private fun readPeer(intent: Intent): PeerHandle? =
        intent.getIntExtra(PEER, 0).takeIf { it > 0 }?.let(::PeerHandle)

    private fun send(peer: PeerHandle, kind: FixtureKind) {
        val sender = transport ?: return
        val number = ++fixtureNumber
        LabConsole.note("Tx attempt #$number · ${kind.label} · ${kind.size} B")
        if (!sender.send(peer, LabFixture(number, kind))) {
            LabConsole.note("Tx #$number skipped · peer unavailable or awaiting lab acceptance")
        }
    }

    private fun arm(peer: PeerHandle?) {
        if (transport == null || lockRun != null) return
        val peers = LabConsole.state.value.peers
        if (peer == null && peers.isNotEmpty() || peer != null && !peers.containsKey(peer)) {
            LabConsole.note("Could not arm · peer state changed")
            return
        }
        lockRun = LockRun(SystemClock.elapsedRealtime(), peer)
        val target = peers[peer]?.alias ?: "next ready peer"
        val message = "Locked test armed for $target · five slots over 10 min"
        LabConsole.lockRun(message)
        LabConsole.note(message)
        handler.postDelayed(testSlot, SLOT_MS)
    }

    private fun runTestSlot() {
        val run = lockRun ?: return
        val elapsed = SystemClock.elapsedRealtime() - run.started
        val peers = LabConsole.state.value.peers
        if (run.peer == null) run.peer = peers.keys.firstOrNull()
        val peer = run.peer
        val slot = run.slot
        when {
            elapsed > slot * SLOT_MS + LATE_MS -> LabConsole.note("Locked slot $slot missed · process resumed late")
            !isScreenOffAndLocked() -> LabConsole.note("Locked slot $slot skipped · phone was awake or unlocked")
            peer == null || !peers.containsKey(peer) -> LabConsole.note("Locked slot $slot skipped · no selected ready peer")
            else -> {
                LabConsole.note("Locked slot $slot · screen off and device locked")
                send(peer, FixtureKind.MULTI_FRAGMENT)
            }
        }
        if (++run.slot <= SLOT_COUNT) {
            handler.postDelayed(testSlot, (run.slot * SLOT_MS - elapsed).coerceAtLeast(0))
        } else {
            cancelRun("Locked test finished")
        }
    }

    private fun isScreenOffAndLocked(): Boolean =
        !getSystemService(PowerManager::class.java).isInteractive &&
            getSystemService(KeyguardManager::class.java).isDeviceLocked

    private fun cancelRun(reason: String) {
        if (lockRun == null) return
        lockRun = null
        handler.removeCallbacks(testSlot)
        LabConsole.lockRun(null)
        LabConsole.note(reason)
    }

    private fun halt(reason: String?) {
        reason?.let(LabConsole::note)
        release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        lockRun = null
        val adapter = transport
        transport = null
        adapter?.stop()
        LabConsole.stop()
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        const val START = "lab.start"
        const val STOP = "lab.stop"
        const val SEND = "lab.send"
        const val ARM = "lab.arm"
        const val CANCEL = "lab.cancel"
        const val PEER = "peer"
        const val KIND = "kind"
        private const val SLOT_COUNT = 5
        private const val SLOT_MS = 120_000L
        private const val LATE_MS = 45_000L
    }
}
