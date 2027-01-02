package org.offlinemesh.chat

import com.google.crypto.tink.PublicKeySign
import org.offlinemesh.core.Id
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64

/** Resource limits. Raise only with measurements; every stored format allows larger values. */
internal object Capacity {
    const val CONTACTS = 256
    const val BLOCKED = 256
    /** Including the owner. The roster format carries up to 16. */
    const val GROUP_MEMBERS = 8
    const val GROUPS = 32
    const val GROUP_MESSAGES = 500
    const val CHANNELS = 16
    /** Posts kept per joined channel, and items carried for channels not joined. */
    const val POSTS = 64
    const val NAME_CHARS = 40
    const val NAME_BYTES = 128
}

/** Display names and local aliases are labels only. They never identify anyone. */
internal object Names {
    // Direction overrides can make one name render as another.
    private val overrides = ('\u202A'..'\u202E') + ('\u2066'..'\u2069') + '\u2028' + '\u2029'

    /** The trimmed name, or null when it is empty, too long, malformed or holds control characters. */
    fun clean(raw: String): String? {
        val name = raw.trim()
        if (name.isEmpty() || name.any { it.isISOControl() || it in overrides }) return null
        val bytes = runCatching { name.encodeToByteArray(throwOnInvalidSequence = true) }.getOrNull() ?: return null
        if (bytes.size > Capacity.NAME_BYTES || name.codePointCount(0, name.length) > Capacity.NAME_CHARS) return null
        return name
    }

    fun decode(bytes: ByteArray): String {
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        require(clean(text) == text)
        return text
    }

    fun short(id: Id) = id.bytes().take(4).joinToString("") { "%02x".format(it) }
}

/** What a scanned code says. [signed] means the identity key vouches for the name and revision. */
internal data class Scanned(val contact: Contact, val name: String, val revision: Int, val signed: Boolean)

/**
 * Version 2 public identity card: the canonical descriptor, routing ID, profile revision and display
 * name, signed by the identity's own Ed25519 key. It proves control of the key, not a real name.
 */
internal object IdentityCard {
    private const val PREFIX = "OM2."
    private const val SIGNATURE = 64
    private const val MAX_BYTES = 1 + Contact.DESCRIPTOR + 32 + 4 + 1 + Capacity.NAME_BYTES + SIGNATURE
    private val domain = "OfflineMesh/IdentityCard/v2".encodeToByteArray()

    fun encode(contact: Contact, revision: Int, name: String, sign: PublicKeySign): String {
        require(revision >= 0 && (name.isEmpty() || Names.clean(name) == name))
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            val label = name.encodeToByteArray()
            it.writeByte(2)
            it.write(contact.descriptor)
            it.write(contact.id.bytes())
            it.writeInt(revision)
            it.writeByte(label.size)
            it.write(label)
        }
        val body = out.toByteArray()
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(body + sign.sign(domain + body))
    }

    /** Accepts current cards and the unsigned version 1 codes of earlier builds. Throws otherwise. */
    fun parse(text: String): Scanned {
        if (text.startsWith("OM1.")) return Scanned(Contact.parse(text), "", 0, false)
        require(text.startsWith(PREFIX) && text.length <= PREFIX.length + (MAX_BYTES * 4 + 2) / 3)
        val encoded = text.substring(PREFIX.length)
        val bytes = Base64.getUrlDecoder().decode(encoded)
        // Only the canonical encoding is accepted.
        require(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) == encoded)
        require(bytes.size > SIGNATURE)
        val body = bytes.copyOf(bytes.size - SIGNATURE)
        val input = DataInputStream(ByteArrayInputStream(body))
        require(input.readUnsignedByte() == 2)
        val contact = Contact.fromDescriptor(ByteArray(Contact.DESCRIPTOR).also(input::readFully))
        require(contact.id == Id(ByteArray(32).also(input::readFully)))
        val revision = input.readInt()
        require(revision >= 0)
        val label = ByteArray(input.readUnsignedByte()).also(input::readFully)
        require(input.available() == 0)
        val name = if (label.isEmpty()) "" else Names.decode(label)
        contact.verify.verify(bytes.copyOfRange(body.size, bytes.size), domain + body)
        return Scanned(contact, name, revision, true)
    }
}
