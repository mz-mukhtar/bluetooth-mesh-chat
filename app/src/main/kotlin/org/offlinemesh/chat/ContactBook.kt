package org.offlinemesh.chat

import org.offlinemesh.core.Id
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.util.Base64

/** Settings and typed record collections. Values are already encrypted by the caller. */
internal interface Store {
    fun get(name: String): ByteArray?
    fun put(name: String, value: ByteArray)
    fun records(kind: String): List<Pair<String, ByteArray>>
    fun putRecord(kind: String, key: String, value: ByteArray)
    fun deleteRecord(kind: String, key: String)
}

/** Encrypted records bound to their collection and key, so rows cannot be swapped. */
internal class Sealed(private val store: Store, private val protection: Protection) {
    private val random = SecureRandom()

    /** Row keys are random. Identity hashes stay inside the ciphertext. */
    fun freshKey(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(16).also(random::nextBytes))

    fun all(kind: String): List<Pair<String, ByteArray>> =
        store.records(kind).map { (key, value) -> key to protection.recover("record:$kind:$key", value) }

    fun put(kind: String, key: String, value: ByteArray) =
        store.putRecord(kind, key, protection.protect("record:$kind:$key", value))

    fun delete(kind: String, key: String) = store.deleteRecord(kind, key)
}

/** A person known to this phone: a saved contact, a blocked identity, or both. */
internal data class Person(
    val contact: Contact,
    val alias: String = "",
    /** The name this identity advertises about itself. */
    val advertised: String = "",
    val revision: Int = 0,
    /** Label carried over from a numbered slot, used only while no name is known. */
    val fallback: String = "",
    val saved: Boolean = true,
    val blocked: Boolean = false,
    val muted: Boolean = false,
    val added: Long = 0,
) {
    val id get() = contact.id
    val display get() = alias.ifEmpty { advertised.ifEmpty { fallback.ifEmpty { "Contact ${Names.short(id)}" } } }

    fun encode(): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeByte(1)
            it.write(contact.descriptor)
            it.writeByte((if (saved) 1 else 0) or (if (blocked) 2 else 0) or (if (muted) 4 else 0))
            it.writeLong(added)
            it.writeInt(revision)
            it.writeUTF(alias)
            it.writeUTF(advertised)
            it.writeUTF(fallback)
        }
        return out.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): Person {
            val input = DataInputStream(ByteArrayInputStream(bytes))
            require(input.readUnsignedByte() == 1)
            val contact = Contact.fromDescriptor(ByteArray(Contact.DESCRIPTOR).also(input::readFully))
            val flags = input.readUnsignedByte()
            val added = input.readLong()
            val revision = input.readInt()
            val result = Person(contact, input.readUTF(), input.readUTF(), revision, input.readUTF(),
                flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, added)
            require(input.available() == 0)
            return result
        }
    }
}

/** An operation the user asked for that cannot be done. The message is shown to them. */
internal class Refused(message: String) : Exception(message)

/** Identity-keyed contacts and blocks. The endpoint's trust sets always follow the stored records. */
internal class ContactBook(private val records: Sealed, private val endpoint: SecureEndpoint) {
    private val rows = linkedMapOf<Id, Pair<String, Person>>()

    init {
        for ((key, bytes) in records.all(KIND)) {
            val person = Person.decode(bytes)
            check(rows.put(person.id, key to person) == null)
            publish(person)
        }
    }

    val people: List<Person> get() = rows.values.map { it.second }
    val saved: List<Person> get() = people.filter { it.saved }
    operator fun get(id: Id): Person? = rows[id]?.second

    private fun publish(person: Person) {
        if (person.saved) endpoint.trust(person.contact) else endpoint.distrust(person.id)
        if (person.blocked) endpoint.blocked.add(person.id) else endpoint.blocked.remove(person.id)
    }

    private fun write(person: Person) {
        val key = rows[person.id]?.first ?: records.freshKey()
        if (!person.saved && !person.blocked) {
            records.delete(KIND, key)
            rows.remove(person.id)
        } else {
            records.put(KIND, key, person.encode())
            rows[person.id] = key to person
        }
        publish(person)
    }

    /** Store a record carried over from an older format, without re-validating its label. */
    fun adopt(person: Person) = write(person)

    private fun known(id: Id) = get(id) ?: throw Refused("That contact no longer exists")

    /**
     * Saves a verified identity. An existing record keeps its alias and settings. [replacing] is an
     * explicit replacement of another contact's key: its alias moves over, its history does not.
     */
    fun save(
        contact: Contact, alias: String?, advertised: String = "", revision: Int = 0,
        replacing: Id? = null, now: Long = System.currentTimeMillis(),
    ): Person {
        if (contact.id == endpoint.identity) throw Refused("This is your own identity card")
        val current = get(contact.id)
        if (current?.blocked == true) throw Refused("Unblock this identity before adding it")
        val old = replacing?.takeIf { it != contact.id }?.let(::known)
        if (current?.saved != true && old?.saved != true && saved.size >= Capacity.CONTACTS) {
            throw Refused("Contact limit of ${Capacity.CONTACTS} reached · remove one first")
        }
        val label = alias?.takeIf { it.isNotBlank() }?.let { Names.clean(it) ?: throw Refused("That name cannot be used") }
        val base = current ?: Person(contact, added = now)
        val newer = revision > base.revision || (base.advertised.isEmpty() && advertised.isNotEmpty())
        val person = base.copy(
            saved = true,
            alias = label ?: base.alias.ifEmpty { old?.alias.orEmpty() },
            advertised = if (newer) advertised else base.advertised,
            revision = maxOf(revision, base.revision),
        )
        write(person)
        endpoint.forget(contact.id)
        if (old != null) remove(old.id)
        return person
    }

    /** A newer authenticated name from a saved contact's own message. */
    fun advertise(id: Id, name: String, revision: Int) {
        val current = get(id) ?: return
        if (revision > current.revision) write(current.copy(advertised = name, revision = revision))
    }

    fun rename(id: Id, alias: String) {
        val label = if (alias.isBlank()) "" else Names.clean(alias) ?: throw Refused("That name cannot be used")
        write(known(id).copy(alias = label))
    }

    fun mute(id: Id, muted: Boolean) = write(known(id).copy(muted = muted))

    fun remove(id: Id) = write(known(id).copy(saved = false))

    /** [contact] is needed to block an identity that was never saved. */
    fun block(id: Id, contact: Contact?, advertised: String = "") {
        val current = get(id) ?: Person(
            contact?.takeIf { it.id == id } ?: throw Refused("That identity is no longer available"),
            advertised = advertised, saved = false,
        )
        if (!current.blocked && people.count { it.blocked && !it.saved } >= Capacity.BLOCKED) {
            throw Refused("Block list is full · unblock someone first")
        }
        write(current.copy(blocked = true))
        endpoint.forget(id)
    }

    fun unblock(id: Id) = write(known(id).copy(blocked = false))

    private companion object { const val KIND = "person" }
}
