package org.offlinemesh.core

import java.util.UUID

/**
 * Which peer session was last met at a radio address, so that a peer already linked is not dialled again
 * under another address. Held in memory for one lab session, bounded, and expired. An address is never
 * an identity: once no ready link to that session remains, the address can be dialled again.
 */
class PeerAddressBook(
    private val clock: () -> Long,
    private val capacity: Int = 32,
    private val ttlMs: Long = 10 * 60_000L,
) {
    private class Entry(val session: UUID, val learnedAt: Long)

    private val entries = LinkedHashMap<String, Entry>()
    val size: Int get() = entries.size

    fun remember(address: String, session: UUID) {
        val now = clock()
        val known = entries[address]
        // Keep the first time for an unchanged pair, so that receiving more data does not extend it.
        if (known != null && known.session == session && now - known.learnedAt < ttlMs) return
        entries.remove(address)
        entries[address] = Entry(session, now)
        if (entries.size > capacity) entries.remove(entries.keys.first())
    }

    fun isAlreadyLinked(address: String, readySessions: Set<UUID>): Boolean {
        val entry = entries[address] ?: return false
        if (clock() - entry.learnedAt >= ttlMs) {
            entries.remove(address)
            return false
        }
        return entry.session in readySessions
    }

    fun clear() = entries.clear()
}
