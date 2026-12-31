package org.offlinemesh.chat

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

internal const val LAB_CHANNEL = "ble_lab"

internal val nearbyPermissions = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.BLUETOOTH_ADVERTISE,
)

internal fun Context.missingNearby(): Array<String> =
    nearbyPermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.toTypedArray()

internal fun Context.missingNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

internal data class LabAccess(val capabilities: List<String>, val blocker: String?)

@SuppressLint("MissingPermission")
internal fun inspectLabAccess(context: Context): LabAccess {
    val manager = context.getSystemService(BluetoothManager::class.java)
    val adapter = manager?.adapter
    val le = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
    val lines = mutableListOf("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}", "BLE feature · ${if (le) "present" else "unavailable"}")
    fun blocked(reason: String) = LabAccess(lines, reason)
    if (!le || adapter == null) return blocked("This phone does not support Bluetooth LE")
    if (context.missingNearby().isNotEmpty()) return blocked("Grant Nearby devices access to scan, advertise, and connect")
    try {
        if (!adapter.isEnabled) return blocked("Bluetooth is off")
        val scanner = adapter.bluetoothLeScanner != null
        val advertiser = adapter.bluetoothLeAdvertiser != null
        lines += "Scanner · ${if (scanner) "available" else "unavailable"}"
        lines += "Advertiser · ${if (advertiser) "available" else "unavailable"}"
        if (!scanner || !advertiser) return blocked("This phone needs both BLE scanning and advertising")
    } catch (_: SecurityException) {
        return blocked("Nearby devices access is unavailable")
    }
    val notifications = context.getSystemService(NotificationManager::class.java)
    if (context.missingNotificationPermission() || !notifications.areNotificationsEnabled() ||
        notifications.getNotificationChannel(LAB_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    ) return blocked("Enable lab notifications so Stop is always visible")
    return LabAccess(lines, null)
}
