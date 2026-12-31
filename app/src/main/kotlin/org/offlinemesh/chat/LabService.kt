package org.offlinemesh.chat

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import org.offlinemesh.chat.ble.BleTransport
import org.offlinemesh.core.FixtureKind
import org.offlinemesh.core.PeerHandle
import org.offlinemesh.core.Transport
import org.offlinemesh.core.Profile
import org.offlinemesh.core.TransportEvent
import java.util.UUID

internal class LabService : Service(), LabPlatform {
    private val handler = Handler(Looper.getMainLooper())
    private val controller = LabController(this)
    private var secure = false
    private var relay = false
    private var mesh: MeshSession? = null
    private var watchingRadio = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeRun: UUID? = null

    private val radioState = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                controller.radioUnavailable()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (!controller.isRunning) {
                secure = intent.getBooleanExtra(SECURE, false)
                relay = secure && intent.getBooleanExtra(RELAY, false)
                controller.start()
            }
            STOP -> controller.halt("Stopped by user")
            SEND -> {
                val peer = readPeer(intent)
                val kind = FixtureKind.entries.getOrNull(intent.getIntExtra(KIND, -1))
                if (peer != null && kind != null) controller.send(peer, kind)
            }
            ARM -> LockMode.entries.getOrNull(intent.getIntExtra(MODE, -1))?.let {
                controller.arm(readPeer(intent), it)
            }
            CANCEL -> controller.cancelTest()
            else -> controller.halt(null)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }

    override fun blocker(): String? = inspectLabAccess(this).blocker

    @SuppressLint("MissingPermission")
    override fun enterForeground() {
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    override fun endService() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun watchRadio() {
        if (watchingRadio) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        // The Bluetooth stack is not the system UID, so API 33+ needs the exported flag.
        // The action is protected: other apps cannot send it.
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(radioState, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(radioState, filter)
        }
        watchingRadio = true
    }

    override fun unwatchRadio() {
        if (!watchingRadio) return
        watchingRadio = false
        unregisterReceiver(radioState)
    }

    override fun openSession(fatal: (String) -> Unit): Transport {
        val session = UUID.randomUUID()
        activeRun = session
        val currentFatal: (String) -> Unit = { reason ->
            if (activeRun == session) fatal(reason)
        }
        LabConsole.start(session.toString().take(8))
        val adapter = BleTransport(this, session, {
            if (activeRun == session) {
                LabConsole.onEvent(it, screenOffAndLocked())
                mesh?.event(it)
            }
        }, currentFatal, if (secure) Profile.SECURE else Profile.FIXTURE, { handle, bytes ->
            if (activeRun == session) mesh?.receive(handle, bytes)
        })
        if (secure) {
            mesh = MeshSession(this, relay, adapter::sendMesh, currentFatal, adapter::closeMeshPeer).also(LabConsole::mesh)
        }
        return adapter
    }

    override fun closeSession() {
        activeRun = null
        mesh?.stop()
        mesh = null
        MeshStorage.last.value = MeshStorage.last.value?.copy(summary = "Mesh stopped")
        LabConsole.stop()
    }

    override fun readyPeers(): Map<PeerHandle, TransportEvent.PeerReady> = LabConsole.state.value.peers

    override fun post(task: Runnable, delayMs: Long) {
        handler.postDelayed(task, delayMs)
    }

    override fun cancel(task: Runnable) = handler.removeCallbacks(task)

    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()

    override fun uptimeMs(): Long = SystemClock.uptimeMillis()

    override fun screenOffAndLocked(): Boolean =
        !getSystemService(PowerManager::class.java).isInteractive &&
            getSystemService(KeyguardManager::class.java).isDeviceLocked

    override fun holdWakeLock(limitMs: Long) {
        releaseWakeLock()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:locked-test")
            .apply {
                setReferenceCounted(false)
                acquire(limitMs)
            }
    }

    override fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun note(text: String) = LabConsole.note(text)

    override fun showLockRun(text: String?) = LabConsole.lockRun(text)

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
            .setContentTitle(if (secure) "Encrypted mesh test" else "Bluetooth lab active")
            .setContentText(if (relay) "Relay enabled" else "Relay off")
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    private fun readPeer(intent: Intent): PeerHandle? =
        intent.getIntExtra(PEER, 0).takeIf { it > 0 }?.let(::PeerHandle)

    companion object {
        const val SECURE = "secure"
        const val RELAY = "relay"
        const val START = "lab.start"
        const val STOP = "lab.stop"
        const val SEND = "lab.send"
        const val ARM = "lab.arm"
        const val CANCEL = "lab.cancel"
        const val PEER = "peer"
        const val KIND = "kind"
        const val MODE = "mode"
    }
}
