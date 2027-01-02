package org.offlinemesh.chat

import org.offlinemesh.core.Admission
import org.offlinemesh.core.Id
import org.offlinemesh.core.Limits
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

internal enum class Membership { INVITED, JOINED, LEFT, REMOVED }

internal data class Member(val contact: Contact, val name: String, val joined: Boolean) {
    val id get() = contact.id
}

internal data class Group(
    val id: Id,
    val owner: Id,
    val revision: Int,
    val name: String,
    val closed: Boolean,
    val members: List<Member>,
    val status: Membership,
    /** Owner only: removed or declined people, kept so they can be told. */
    val former: List<Contact> = emptyList(),
    val muted: Boolean = false,
    /** Owner only: people still to be sent the current roster. */
    val announce: Set<Id> = emptySet(),
    /** Member only: an answer still to be sent to the owner. */
    val answer: Boolean = false,
    /** Owner only: the roster envelope last queued to each person, cancelled when superseded. */
    val sent: Map<Id, Id> = emptyMap(),
    /** Owner only: the revision at which someone was added again. Older answers from them are void. */
    val since: Map<Id, Int> = emptyMap(),
) {
    fun member(id: Id) = members.firstOrNull { it.id == id }
    val route get() = "group/${stableItemKey(id)}"
}

internal data class Copy(val to: Id, val envelope: Id, val delivered: Boolean = false)

/** One logical message. [copies] holds one envelope per recipient for messages sent from this phone. */
internal data class GroupMessage(
    val group: Id, val id: Id, val sender: Id, val created: Long, val text: String,
    val copies: List<Copy> = emptyList(),
)

/** The body formats in docs/GROUP_DESIGN.md. Every parser bound is checked before allocation. */
internal sealed interface GroupContent {
    val group: Id

    data class Message(
        override val group: Id, val revision: Int, val id: Id, val created: Long, val text: String,
    ) : GroupContent

    data class Roster(
        override val group: Id, val revision: Int, val closed: Boolean, val name: String,
        val members: List<Member>,
    ) : GroupContent

    data class Answer(override val group: Id, val revision: Int, val join: Boolean) : GroupContent

    fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            fun label(text: String) {
                val encoded = text.encodeToByteArray()
                out.writeByte(encoded.size)
                out.write(encoded)
            }
            when (this) {
                is Message -> {
                    out.writeByte(1); out.write(group.bytes()); out.writeInt(revision); out.write(id.bytes())
                    out.writeLong(created); out.write(text.encodeToByteArray())
                }
                is Roster -> {
                    out.writeByte(2); out.write(group.bytes()); out.writeInt(revision); out.writeBoolean(closed)
                    label(name)
                    out.writeByte(members.size)
                    for (member in members) {
                        out.write(member.contact.descriptor, 3, 32)
                        out.write(member.contact.descriptor, 37, 32)
                        out.writeBoolean(member.joined)
                        label(member.name)
                    }
                }
                is Answer -> {
                    out.writeByte(3); out.write(group.bytes()); out.writeInt(revision); out.writeBoolean(join)
                }
            }
        }
        return bytes.toByteArray()
    }

    companion object {
        const val WIRE_MEMBERS = 16
        const val ROSTER_NAME = 32

        /** A member label cut at a code point so that it fits the roster. */
        fun rosterName(name: String): String {
            var end = name.length
            while (end > 0 && name.substring(0, end).encodeToByteArray().size > ROSTER_NAME) {
                end = name.offsetByCodePoints(end, -1)
            }
            return name.substring(0, end).trim()
        }

        fun parse(bytes: ByteArray): GroupContent? = runCatching {
            require(bytes.size in 22..Limits.STRUCTURED)
            val input = DataInputStream(ByteArrayInputStream(bytes))
            fun read(size: Int) = ByteArray(size).also(input::readFully)
            fun flag() = input.readUnsignedByte().also { require(it in 0..1) } == 1
            fun label(max: Int): String {
                val encoded = read(input.readUnsignedByte().also { require(it <= max) })
                return if (encoded.isEmpty()) "" else Names.decode(encoded)
            }
            val type = input.readUnsignedByte()
            val group = Id(read(16))
            val revision = input.readInt()
            require(revision > 0)
            val result = when (type) {
                1 -> {
                    val id = Id(read(16))
                    val created = input.readLong()
                    val text = read(input.available()).decodeToString(throwOnInvalidSequence = true)
                    require(text.isNotBlank() && text.encodeToByteArray().size <= Limits.TEXT)
                    Message(group, revision, id, created, text)
                }
                2 -> {
                    val closed = flag()
                    val name = label(Capacity.NAME_BYTES)
                    require(name.isNotEmpty())
                    val count = input.readUnsignedByte()
                    require(count in 1..WIRE_MEMBERS)
                    val members = List(count) {
                        val encryption = read(32)
                        val signing = read(32)
                        val joined = flag()
                        val descriptor = byteArrayOf(1, 1, 32) + encryption + byteArrayOf(1, 32) + signing
                        Member(Contact.fromDescriptor(descriptor), label(ROSTER_NAME), joined)
                    }
                    require(members.mapTo(HashSet()) { it.id }.size == members.size)
                    Roster(group, revision, closed, name, members)
                }
                3 -> Answer(group, revision, flag())
                else -> error("Unknown group content")
            }
            require(input.available() == 0)
            result
        }.getOrNull()
    }
}

/** Group state on this phone and the rules for changing it from authenticated content. */
internal class GroupBook(private val records: Sealed, private val self: Contact) {
    private val rows = linkedMapOf<Id, Pair<String, Group>>()
    private val log = linkedMapOf<String, GroupMessage>()

    init {
        for ((key, bytes) in records.all(GROUP)) {
            val group = decodeGroup(bytes)
            rows[group.id] = key to group
        }
        for ((key, bytes) in records.all(MESSAGE)) log[key] = decodeMessage(bytes)
    }

    val groups: List<Group> get() = rows.values.map { it.second }
    val messages: List<GroupMessage> get() = log.values.toList()
    operator fun get(id: Id): Group? = rows[id]?.second

    /** Whose keys this phone may verify and encrypt to because of a shared group. */
    fun peer(id: Id): Contact? {
        for (group in groups) {
            val found = when {
                group.owner == self.id -> group.member(id)?.contact ?: group.former.firstOrNull { it.id == id }
                group.status == Membership.LEFT -> group.member(id)?.contact?.takeIf { id == group.owner }
                group.status == Membership.REMOVED || group.closed -> null
                else -> group.member(id)?.contact
            }
            if (found != null && found.id != self.id) return found
        }
        return null
    }

    /** Whether current state allows this content. A refused transfer is retried by its sender. */
    fun permits(sender: Contact, saved: Boolean, bytes: ByteArray): Boolean {
        val content = GroupContent.parse(bytes) ?: return false
        val group = get(content.group)
        return when (content) {
            is GroupContent.Message ->
                group != null && !group.closed && group.status == Membership.JOINED && group.member(sender.id) != null
            is GroupContent.Roster -> {
                val members = content.members
                val fits = members.size <= Capacity.GROUP_MEMBERS &&
                    (content.closed || members.any { it.id == sender.id })
                // An unknown group is accepted only as an invitation from a saved contact.
                fits && if (group != null) group.owner == sender.id
                else saved && (members.none { it.id == self.id } || rows.size < Capacity.GROUPS)
            }
            is GroupContent.Answer -> group != null && group.owner == self.id &&
                (group.member(sender.id) != null || group.former.any { it.id == sender.id })
        }
    }

    class Change(val admission: Admission, val arrival: Arrival?)

    /** The durable effect of permitted content, or null when it is stale, repeated or not for us. */
    fun admission(sender: Contact, bytes: ByteArray, senderName: String): Change? {
        val content = GroupContent.parse(bytes) ?: return null
        val group = get(content.group)
        return when (content) {
            is GroupContent.Message -> message(checkNotNull(group), sender, content, senderName)
            is GroupContent.Roster -> roster(group, sender, content)
            is GroupContent.Answer -> answer(checkNotNull(group), sender, content)
        }
    }

    private fun message(group: Group, sender: Contact, content: GroupContent.Message, name: String): Change? {
        val key = messageKey(group.id, sender.id, content.id)
        if (key in log) return null
        val value = GroupMessage(group.id, content.id, sender.id, content.created, content.text)
        // A member working from an old list gets the current one again.
        val behind = group.owner == self.id && content.revision < group.revision
        val label = name.ifEmpty { group.member(sender.id)?.name.orEmpty() }
            .ifEmpty { "Member ${Names.short(sender.id)}" }
        return Change(object : Admission {
            override fun persist() {
                writeMessage(key, value)
                if (behind) write(group.copy(announce = group.announce + sender.id))
            }

            override fun committed() {
                keepMessage(key, value)
                if (behind) keep(group.copy(announce = group.announce + sender.id))
            }
        }, Arrival(group.route, Category.GROUP, group.name, "$label: ${content.text}", group.muted))
    }

    private fun change(group: Group, arrival: Arrival?) = Change(object : Admission {
        override fun persist() = write(group)
        override fun committed() = keep(group)
    }, arrival)

    private fun roster(old: Group?, sender: Contact, content: GroupContent.Roster): Change? {
        if (old != null && content.revision <= old.revision) return null
        val mine = content.members.firstOrNull { it.id == self.id }
        if (old == null && (mine == null || content.closed)) return null
        var answer = false
        val status = when {
            content.closed || mine == null -> Membership.REMOVED
            old == null -> Membership.INVITED
            old.status == Membership.JOINED || old.status == Membership.INVITED -> old.status
            // The owner has not seen that this phone left. Say so again.
            old.status == Membership.LEFT && mine.joined -> Membership.LEFT.also { answer = true }
            else -> Membership.INVITED
        }
        val next = Group(
            content.group, sender.id, content.revision, content.name, content.closed, content.members, status,
            muted = old?.muted == true,
            // The owner has not seen this phone's acceptance, for example after adding it again.
            answer = answer || (old?.answer == true && status == old.status) ||
                (old?.status == Membership.JOINED && status == Membership.JOINED && mine?.joined == false),
        )
        val invited = status == Membership.INVITED && old?.status != Membership.INVITED
        return change(next, if (!invited) null
            else Arrival(next.route, Category.REQUEST, next.name, "Group invitation", false))
    }

    private fun answer(group: Group, sender: Contact, content: GroupContent.Answer): Change? {
        if (content.revision < (group.since[sender.id] ?: 0)) return null
        val member = group.member(sender.id)
        val others = group.members.map { it.id }.filter { it != self.id }.toSet()
        val next = when {
            // Someone already removed answers: tell them again.
            member == null -> group.copy(announce = group.announce + sender.id)
            group.closed -> group.copy(announce = group.announce + sender.id)
            content.join && member.joined -> group.copy(announce = group.announce + sender.id)
            content.join -> group.copy(
                revision = group.revision + 1,
                members = group.members.map { if (it.id == sender.id) it.copy(joined = true) else it },
                announce = others,
            )
            else -> group.copy(
                revision = group.revision + 1,
                members = group.members.filter { it.id != sender.id },
                former = former(group, member.contact),
                announce = others,
            )
        }
        return change(next, null)
    }

    private fun former(group: Group, removed: Contact) =
        (group.former.filter { it.id != removed.id } + removed).takeLast(GroupContent.WIRE_MEMBERS)

    // Owner operations. Each publishes a new revision to everyone affected.

    private fun owned(id: Id): Group {
        val group = get(id) ?: throw Refused("That group is no longer on this phone")
        if (group.owner != self.id) throw Refused("Only the group owner can do that")
        if (group.closed) throw Refused("This group is closed")
        return group
    }

    private fun publish(group: Group, removed: Set<Id> = emptySet()) = save(group.copy(
        revision = group.revision + 1,
        announce = group.members.map { it.id }.filter { it != self.id }.toSet() + removed,
    ))

    fun create(name: String, ownName: String, others: List<Pair<Contact, String>>): Group {
        val label = Names.clean(name) ?: throw Refused("Choose a group name")
        if (others.isEmpty()) throw Refused("Choose at least one contact")
        if (others.size + 1 > Capacity.GROUP_MEMBERS) throw Refused("A group holds ${Capacity.GROUP_MEMBERS} people")
        if (rows.size >= Capacity.GROUPS) throw Refused("Group limit reached · delete one first")
        val members = listOf(Member(self, GroupContent.rosterName(ownName), true)) +
            others.map { Member(it.first, GroupContent.rosterName(it.second), false) }
        val group = Group(Id.fresh(), self.id, 1, label, false, members, Membership.JOINED,
            announce = others.map { it.first.id }.toSet())
        save(group)
        return group
    }

    fun rename(id: Id, name: String) =
        publish(owned(id).copy(name = Names.clean(name) ?: throw Refused("Choose a group name")))

    fun add(id: Id, contact: Contact, name: String) {
        val group = owned(id)
        if (group.member(contact.id) != null) throw Refused("Already in this group")
        if (group.members.size >= Capacity.GROUP_MEMBERS) throw Refused("A group holds ${Capacity.GROUP_MEMBERS} people")
        publish(group.copy(
            members = group.members + Member(contact, GroupContent.rosterName(name), false),
            former = group.former.filter { it.id != contact.id },
            since = group.since + (contact.id to group.revision + 1),
        ))
    }

    fun remove(id: Id, member: Id) {
        val group = owned(id)
        val removed = group.member(member)?.takeIf { member != self.id } ?: throw Refused("Not a member")
        publish(group.copy(members = group.members.filter { it.id != member },
            former = former(group, removed.contact)), setOf(member))
    }

    fun close(id: Id) = publish(owned(id).copy(closed = true))

    fun resend(id: Id) {
        val group = owned(id)
        save(group.copy(announce = group.members.map { it.id }.filter { it != self.id }.toSet()))
    }

    // Member operations.

    private fun known(id: Id) = get(id) ?: throw Refused("That group is no longer on this phone")

    fun accept(id: Id) {
        val group = known(id)
        if (group.closed || (group.status != Membership.INVITED && group.status != Membership.JOINED)) {
            throw Refused("This invitation is no longer open")
        }
        save(group.copy(status = Membership.JOINED, answer = true))
    }

    /** Leave, or decline an invitation. The history stays on this phone. */
    fun leave(id: Id) {
        val group = known(id)
        if (group.owner == self.id) throw Refused("The owner closes the group instead of leaving it")
        save(group.copy(status = Membership.LEFT, answer = true))
    }

    fun mute(id: Id, muted: Boolean) = save(known(id).copy(muted = muted))

    fun delete(id: Id) {
        val group = known(id)
        val finished = group.closed || group.status == Membership.LEFT || group.status == Membership.REMOVED
        if (!finished) throw Refused("Leave or close the group first")
        if (group.announce.isNotEmpty() || group.answer) throw Refused("A notice is still waiting to be queued")
        for ((key, message) in log.entries.toList()) {
            if (message.group == id) {
                records.delete(MESSAGE, key)
                log.remove(key)
            }
        }
        records.delete(GROUP, rows.getValue(id).first)
        rows.remove(id)
    }

    fun clearMessages() {
        log.keys.toList().forEach { records.delete(MESSAGE, it) }
        log.clear()
    }

    fun addOutgoing(message: GroupMessage) {
        val key = messageKey(message.group, message.sender, message.id)
        writeMessage(key, message)
        keepMessage(key, message)
    }

    /** Record one recipient's verified receipt. */
    fun delivered(envelope: Id) {
        val (key, message) = log.entries.firstOrNull { entry -> entry.value.copies.any { it.envelope == envelope } }
            ?.toPair() ?: return
        val next = message.copy(copies = message.copies.map {
            if (it.envelope == envelope) it.copy(delivered = true) else it
        })
        records.put(MESSAGE, key, encodeMessage(next))
        log[key] = next
    }

    fun save(group: Group) {
        write(group)
        keep(group)
    }

    private fun write(group: Group) {
        val key = rows[group.id]?.first ?: records.freshKey().also { rows[group.id] = it to group }
        records.put(GROUP, key, encodeGroup(group))
    }

    private fun keep(group: Group) {
        rows[group.id] = rows.getValue(group.id).first to group
    }

    private fun writeMessage(key: String, message: GroupMessage) {
        records.put(MESSAGE, key, encodeMessage(message))
        if (key !in log && log.size >= Capacity.GROUP_MESSAGES) records.delete(MESSAGE, log.keys.first())
    }

    private fun keepMessage(key: String, message: GroupMessage) {
        if (key !in log && log.size >= Capacity.GROUP_MESSAGES) log.remove(log.keys.first())
        log[key] = message
    }

    /** One record per sender and message ID, so a repeat is stored once. */
    private fun messageKey(group: Id, sender: Id, id: Id) =
        stableItemKey(Id(Id.digest(group.bytes() + sender.bytes() + id.bytes()).bytes().copyOf(16)))

    private fun DataOutputStream.id(id: Id) = write(id.bytes())
    private fun DataInputStream.id(size: Int) = Id(ByteArray(size).also(::readFully))
    private fun DataInputStream.contact() =
        Contact.fromDescriptor(ByteArray(Contact.DESCRIPTOR).also(::readFully))

    private fun encodeGroup(group: Group): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(1)
            out.id(group.id); out.id(group.owner)
            out.writeInt(group.revision); out.writeUTF(group.name); out.writeBoolean(group.closed)
            out.writeByte(group.status.ordinal); out.writeBoolean(group.muted); out.writeBoolean(group.answer)
            out.writeByte(group.members.size)
            for (member in group.members) {
                out.write(member.contact.descriptor); out.writeUTF(member.name); out.writeBoolean(member.joined)
            }
            out.writeByte(group.former.size)
            group.former.forEach { out.write(it.descriptor) }
            out.writeByte(group.announce.size)
            group.announce.forEach { out.id(it) }
            out.writeByte(group.sent.size)
            for ((to, envelope) in group.sent) { out.id(to); out.id(envelope) }
            out.writeShort(group.since.size)
            for ((member, revision) in group.since) { out.id(member); out.writeInt(revision) }
        }
        return bytes.toByteArray()
    }

    private fun decodeGroup(bytes: ByteArray): Group {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readUnsignedByte() == 1)
        val id = input.id(16)
        val owner = input.id(32)
        val revision = input.readInt()
        val name = input.readUTF()
        val closed = input.readBoolean()
        val status = Membership.entries[input.readUnsignedByte()]
        val muted = input.readBoolean()
        val answer = input.readBoolean()
        val members = List(input.readUnsignedByte()) { Member(input.contact(), input.readUTF(), input.readBoolean()) }
        val former = List(input.readUnsignedByte()) { input.contact() }
        val announce = List(input.readUnsignedByte()) { input.id(32) }.toSet()
        val sent = List(input.readUnsignedByte()) { input.id(32) to input.id(16) }.toMap()
        val since = if (input.available() == 0) emptyMap()
            else List(input.readUnsignedShort()) { input.id(32) to input.readInt() }.toMap()
        return Group(id, owner, revision, name, closed, members, status, former, muted, announce, answer, sent, since)
    }

    private fun encodeMessage(message: GroupMessage): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeByte(1)
            out.id(message.group); out.id(message.id); out.id(message.sender)
            out.writeLong(message.created); out.writeUTF(message.text)
            out.writeByte(message.copies.size)
            for (copy in message.copies) { out.id(copy.to); out.id(copy.envelope); out.writeBoolean(copy.delivered) }
        }
        return bytes.toByteArray()
    }

    private fun decodeMessage(bytes: ByteArray): GroupMessage {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readUnsignedByte() == 1)
        val group = input.id(16)
        val id = input.id(16)
        val sender = input.id(32)
        val created = input.readLong()
        val text = input.readUTF()
        val copies = List(input.readUnsignedByte()) { Copy(input.id(32), input.id(16), input.readBoolean()) }
        return GroupMessage(group, id, sender, created, text, copies)
    }

    private companion object {
        const val GROUP = "group"
        const val MESSAGE = "gmsg"
    }
}
