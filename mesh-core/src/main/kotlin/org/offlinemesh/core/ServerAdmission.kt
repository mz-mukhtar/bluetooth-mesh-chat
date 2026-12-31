package org.offlinemesh.core

/**
 * GATT server connections that have not subscribed. Android also reports this device's own outgoing
 * connections to its server, so a connection becomes a link only when the remote enables indications.
 * Entries here hold no link slot, are never cancelled, and are bounded.
 */
class ServerAdmission<K : Any>(private val maxLinks: Int, private val capacity: Int = 16) {
    sealed interface Decision {
        data class Admit(val mtu: Int) : Decision
        data object AlreadyLinked : Decision
        data object Full : Decision
    }

    private val observed = LinkedHashMap<K, Int>()
    val observedCount: Int get() = observed.size

    fun connected(device: K) {
        if (device !in observed) remember(device, ValueSize.DEFAULT_MTU)
    }

    /** May arrive before [connected] and before the subscription. */
    fun mtuChanged(device: K, mtu: Int) = remember(device, mtu)

    fun disconnected(device: K) {
        observed.remove(device)
    }

    /** The remote enabled indications. A missing connection or MTU report does not prevent admission. */
    fun subscribe(device: K, linked: Boolean, liveLinks: Int): Decision = when {
        linked -> Decision.AlreadyLinked
        liveLinks >= maxLinks -> Decision.Full
        else -> Decision.Admit(observed[device] ?: ValueSize.DEFAULT_MTU)
    }

    fun clear() = observed.clear()

    private fun remember(device: K, mtu: Int) {
        observed[device] = mtu
        if (observed.size > capacity) observed.remove(observed.keys.first())
    }
}
