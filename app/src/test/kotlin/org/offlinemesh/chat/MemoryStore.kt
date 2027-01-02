package org.offlinemesh.chat

/** In-memory stand-in for the protected database. */
internal class MemoryStore : Store {
    val values = mutableMapOf<String, ByteArray>()
    val collections = linkedMapOf<Pair<String, String>, ByteArray>()
    var failWrites = false
    override fun get(name: String) = values[name]
    override fun put(name: String, value: ByteArray) {
        check(!failWrites) { "Write failed" }
        values[name] = value
    }
    override fun records(kind: String) =
        collections.entries.filter { it.key.first == kind }.map { it.key.second to it.value }
    override fun putRecord(kind: String, key: String, value: ByteArray) {
        check(!failWrites) { "Write failed" }
        collections[kind to key] = value
    }
    override fun deleteRecord(kind: String, key: String) {
        check(!failWrites) { "Write failed" }
        collections.remove(kind to key)
    }
}
