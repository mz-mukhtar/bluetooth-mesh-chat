package org.offlinemesh.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

enum class Box { OUT, RELAY, IN, SEEN }
data class Attempt(
    val session: UUID,
    val count: Int,
    val total: Int,
    val retryAt: Long,
    val accepted: Boolean = false,
)

data class Entry(
    val id: Id,
    val digest: Id,
    val box: Box,
    val expires: Long,
    val forget: Long,
    val envelope: Envelope? = null,
    val previous: Id? = null,
    val hops: Int = 0,
    val history: Id? = null,
    val delivered: Boolean = false,
    val attempts: Map<Id, Attempt> = emptyMap(),
) {
    val pending: Boolean
        get() {
            if (delivered || (box != Box.OUT && box != Box.RELAY)) return false
            val header = checkNotNull(envelope).header
            if (box == Box.OUT && header.kind == Kind.TEXT) return true
            return attempts[header.destination]?.accepted != true
        }

    fun tombstone() = Entry(id, digest, Box.SEEN, expires, forget, delivered = delivered)

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(1)
            out.write(id.bytes())
            out.write(digest.bytes())
            out.writeByte(box.ordinal)
            out.writeLong(expires)
            out.writeLong(forget)
            out.writeBoolean(delivered)
            out.writeByte(hops)
            for (part in listOf(envelope?.encode(), previous?.bytes(), history?.bytes())) {
                out.writeShort(part?.size ?: 0)
                if (part != null) out.write(part)
            }
            out.writeByte(attempts.size)
            for ((peer, attempt) in attempts) {
                out.write(peer.bytes())
                out.writeLong(attempt.session.mostSignificantBits)
                out.writeLong(attempt.session.leastSignificantBits)
                out.writeByte(attempt.count)
                out.writeByte(attempt.total)
                out.writeLong(attempt.retryAt)
                out.writeBoolean(attempt.accepted)
            }
        }
        return bytes.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): Entry {
            require(bytes.size <= 8192)
            val input = DataInputStream(ByteArrayInputStream(bytes))
            fun read(size: Int) = Id(ByteArray(size).also(input::readFully))
            fun part(max: Int): Id? {
                val size = input.readUnsignedShort()
                require(size <= max)
                return if (size == 0) null else read(size)
            }
            require(input.readUnsignedByte() == 1)
            val id = read(16)
            val digest = read(32)
            val box = Box.entries[input.readUnsignedByte()]
            val expires = input.readLong()
            val forget = input.readLong()
            val delivered = input.readBoolean()
            val hops = input.readUnsignedByte()
            val envelope = part(2216)?.let { requireNotNull(Envelope.decode(it.bytes())) }
            require(if (box == Box.SEEN) envelope == null else envelope?.header?.id == id && envelope.digest == digest)
            val previous = part(32)
            val history = part(Limits.TEXT)
            val attempts = mutableMapOf<Id, Attempt>()
            repeat(input.readUnsignedByte().also { require(it <= Limits.PEERS) }) {
                val peer = read(32)
                val session = UUID(input.readLong(), input.readLong())
                attempts[peer] = Attempt(
                    session, input.readUnsignedByte(), input.readUnsignedByte(), input.readLong(), input.readBoolean(),
                )
            }
            require(input.available() == 0)
            return Entry(id, digest, box, expires, forget, envelope, previous, hops, history, delivered, attempts)
        }
    }
}

/** Single writer. apply must commit all changes, including the time watermark, or throw. */
interface Journal {
    fun load(): Pair<Long, List<Entry>>
    fun apply(now: Long, changes: List<Entry>, deletes: List<Id>)
    fun applyWithAdmission(now: Long, changes: List<Entry>, deletes: List<Id>, admission: Admission) {
        error("Journal cannot atomically persist an endpoint admission")
    }
}

interface HistoryJournal : Journal {
    fun history(limit: Int): List<Entry>
    fun clearHistory(now: Long, changes: List<Entry>)
    fun clearHistoryFor(now: Long, changes: List<Entry>, archived: List<Id>)
}
