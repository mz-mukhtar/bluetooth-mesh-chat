package org.offlinemesh.chat

import com.google.crypto.tink.*
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.google.crypto.tink.config.TinkConfig
import com.google.crypto.tink.hybrid.HpkeParameters
import com.google.crypto.tink.hybrid.HpkePublicKey
import com.google.crypto.tink.signature.Ed25519PublicKey
import com.google.crypto.tink.signature.PredefinedSignatureParameters
import com.google.crypto.tink.util.Bytes
import org.offlinemesh.core.*
import java.nio.ByteBuffer
import java.util.Base64

internal object Suite {
    init { TinkConfig.register() }
    val hpke: HpkeParameters = HpkeParameters.builder()
        .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
        .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
        .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
        .setVariant(HpkeParameters.Variant.NO_PREFIX)
        .build()
    val signing = PredefinedSignatureParameters.ED25519WithRawOutput
    val storage = PredefinedAeadParameters.AES256_GCM

    fun context(h: Header) = "OfflineMesh/HPKE/v1".encodeToByteArray() + h.encode()
    fun signed(h: Header, ciphertext: ByteArray) =
        "OfflineMesh/Signature/v1".encodeToByteArray() +
            ByteBuffer.allocate(104 + ciphertext.size).putShort(100).put(h.encode())
                .putShort(ciphertext.size.toShort()).put(ciphertext).array()
}

internal inline fun <reified P> KeysetHandle.primitive(): P =
    getPrimitive(RegistryConfiguration.get(), P::class.java)

private fun publicHandle(key: Key) = KeysetHandle.newBuilder()
    .addEntry(KeysetHandle.importKey(key).withRandomId().makePrimary()).build()

internal fun Id.fingerprint() = bytes().joinToString("") { "%02x".format(it) }.chunked(8).joinToString(" ")

internal class Contact private constructor(encryption: ByteArray, signing: ByteArray) {
    val descriptor = byteArrayOf(1, 1, 32) + encryption + byteArrayOf(1, 32) + signing
    val id = Id.digest(descriptor)
    val qr = "OM1." + Base64.getUrlEncoder().withoutPadding().encodeToString(descriptor + id.bytes())
    val encrypt: HybridEncrypt
    val verify: PublicKeyVerify

    init {
        require(encryption.size == 32 && signing.size == 32 && !encryption.contentEquals(signing))
        require(signing.any { it.toInt() != 0 })
        val key = HpkePublicKey.create(Suite.hpke, Bytes.copyFrom(encryption), null)
        encrypt = publicHandle(key).primitive()
        verify = publicHandle(Ed25519PublicKey.create(Bytes.copyFrom(signing))).primitive()
        // Exercise the library's X25519 input checks before accepting a contact.
        encrypt.encrypt(byteArrayOf(0), "OfflineMesh/ContactCheck/v1".encodeToByteArray())
    }

    companion object {
        const val DESCRIPTOR = 69

        /** The public identity a sender puts inside the encrypted body of each text. */
        fun fromDescriptor(bytes: ByteArray): Contact {
            require(bytes.size == DESCRIPTOR)
            val result = Contact(bytes.copyOfRange(3, 35), bytes.copyOfRange(37, 69))
            require(result.descriptor.contentEquals(bytes))
            return result
        }

        fun parse(text: String): Contact {
            require(text.length == 139 && text.startsWith("OM1."))
            val bytes = Base64.getUrlDecoder().decode(text.substring(4))
            require(bytes.size == 101)
            val result = Contact(bytes.copyOfRange(3, 35), bytes.copyOfRange(37, 69))
            require(result.qr == text)
            return result
        }

        fun local(decryption: KeysetHandle, signing: KeysetHandle): Contact {
            val hpke = decryption.publicKeysetHandle.primary.key as HpkePublicKey
            val ed = signing.publicKeysetHandle.primary.key as Ed25519PublicKey
            require(hpke.parameters == Suite.hpke && ed.parameters == Suite.signing)
            return Contact(hpke.publicKeyBytes.toByteArray(), ed.publicKeyBytes.toByteArray())
        }
    }
}

/** Someone who wrote to this identity but is not a saved contact. The name behind the key is unproven. */
internal data class Unsaved(val contact: Contact, val count: Int, val name: String = "", val revision: Int = 0) {
    val display get() = name.ifEmpty { "Contact ${Names.short(contact.id)}" }
}

/** An authenticated incoming text, held only until the router commits it. */
internal class Opening(
    val envelope: Id, val sender: Contact, val unsaved: Boolean,
    val name: String, val revision: Int, val data: ByteArray,
    /** Group content rather than a private text. */
    val structured: Boolean,
)

private const val INTRODUCED = 0x80
private const val STRUCTURED = 0x40
private const val PROFILE = 0x20
private const val FLAGS = INTRODUCED or STRUCTURED or PROFILE

internal class SecureEndpoint(decryption: KeysetHandle, signing: KeysetHandle) : Endpoint {
    val self = Contact.local(decryption, signing)
    override val identity = self.id
    override val profile = Profile.SECURE
    private val decrypt = decryption.primitive<HybridDecrypt>()
    private val sign = signing.primitive<PublicKeySign>()
    private val trusted = linkedMapOf<Id, Contact>()
    val contacts: Map<Id, Contact> get() = trusted
    val blocked = mutableSetOf<Id>()
    private val requests = arrayOfNulls<Unsaved>(SENDERS)
    val unsaved get() = requests.filterNotNull()
    var saveUnsaved: (Int, Unsaved?) -> Unit = { _, _ -> }
    /** Display name and revision sent inside each text, encrypted to its recipient only. */
    var ownName = ""
    var ownRevision = 0
    /** Extra durable effects of an accepted message, committed with the inbox row. */
    var onAdmit: (Opening) -> Admission? = { null }
    private var opening: Opening? = null
    /** Public keys of people this phone shares a group with. They need not be contacts. */
    var member: (Id) -> Contact? = { null }
    /** Whether the current group state permits this content from this sender. */
    var permits: (sender: Contact, saved: Boolean, content: ByteArray) -> Boolean = { _, _, _ -> false }

    private fun slotOf(id: Id) = requests.indexOfFirst { it?.contact?.id == id }

    fun request(id: Id): Unsaved? = requests.getOrNull(slotOf(id))

    fun restore(index: Int, value: Unsaved) { requests[index] = value }

    fun forget(id: Id) {
        val index = slotOf(id)
        if (index < 0) return
        saveUnsaved(index, null)
        requests[index] = null
    }

    fun trust(candidate: Contact) {
        require(candidate.id != identity)
        trusted[candidate.id] = candidate
    }

    fun distrust(id: Id) { trusted.remove(id) }

    fun saved(id: Id) = id in trusted

    fun card() = IdentityCard.encode(self, ownRevision, ownName, sign)

    /** Signs public channel content, which carries its own domain separation. */
    fun signPublic(data: ByteArray): ByteArray = sign.sign(data)

    private fun recipient(id: Id) = trusted[id] ?: member(id)

    override fun pinned(destination: Id) = destination !in blocked && recipient(destination) != null

    override fun answerable(destination: Id) =
        destination !in blocked && (pinned(destination) || slotOf(destination) >= 0)

    override fun seal(header: Header, payload: ByteArray): Envelope {
        require(header.profile == profile && header.origin == identity)
        // Texts go to saved contacts and group members only. A receipt may also answer an unsaved sender.
        val recipient = recipient(header.destination)?.takeIf { header.destination !in blocked }
            ?: checkNotNull(
                if (header.kind != Kind.RECEIPT || header.destination in blocked) null
                else request(header.destination)?.contact
                    ?: opening?.sender?.takeIf { it.id == header.destination },
            )
        val structured = header.kind == Kind.TEXT && payload.firstOrNull() == Limits.MARK
        val content = if (structured) payload.copyOfRange(1, payload.size) else payload
        val limit = if (structured) Limits.STRUCTURED else Limits.TEXT
        require(if (header.kind == Kind.TEXT) content.size in 1..limit else content.size == 48)
        val plain = if (header.kind == Kind.TEXT) {
            val name = ownName.encodeToByteArray()
            val about = if (name.isEmpty()) byteArrayOf() else
                ByteBuffer.allocate(5 + name.size).putInt(ownRevision).put(name.size.toByte()).put(name).array()
            val flags = INTRODUCED or (if (about.isEmpty()) 0 else PROFILE) or (if (structured) STRUCTURED else 0)
            byteArrayOf((flags or header.kind.ordinal).toByte()) + self.descriptor + about + content
        } else {
            byteArrayOf(header.kind.ordinal.toByte()) + content
        }
        val encrypted = recipient.encrypt.encrypt(plain, Suite.context(header))
        return Envelope(header, Id(encrypted), Id(sign.sign(Suite.signed(header, encrypted))))
    }

    override fun open(envelope: Envelope): Opened? {
        opening = null
        val h = envelope.header
        if (h.profile != profile || h.destination != identity || h.origin in blocked) return null
        val saved = trusted[h.origin]
        val known = saved ?: member(h.origin)
        return runCatching {
            val body = envelope.body.bytes()
            fun verify(sender: Contact) =
                sender.verify.verify(envelope.signature.bytes(), Suite.signed(h, body))
            // A saved key is checked before decryption. An unsaved key is only known after it.
            if (known != null) verify(known) else require(h.kind == Kind.TEXT)
            val plain = decrypt.decrypt(body, Suite.context(h))
            require(plain.isNotEmpty())
            val first = plain[0].toInt() and 0xff
            require(first and FLAGS.inv() == h.kind.ordinal)
            var start = 1
            var sender = known
            val structured = first and STRUCTURED != 0
            var name = ""
            var revision = 0
            if (first and INTRODUCED != 0) {
                require(h.kind == Kind.TEXT && plain.size > 1 + Contact.DESCRIPTOR)
                val introduced = Contact.fromDescriptor(plain.copyOfRange(1, 1 + Contact.DESCRIPTOR))
                require(introduced.id == h.origin)
                start += Contact.DESCRIPTOR
                if (known == null) {
                    verify(introduced)
                    sender = introduced
                }
            } else {
                require(known != null && first and (PROFILE or STRUCTURED) == 0)
            }
            // A text from anyone unsaved counts as a request, with or without an introduction (a group
            // member's key is already known). Group content never creates one.
            if (h.kind == Kind.TEXT && saved == null && !structured) {
                val request = request(h.origin)
                require(if (request != null) request.count < MESSAGES else requests.any { it == null })
            }
            if (first and PROFILE != 0) {
                val about = ByteBuffer.wrap(plain, start, plain.size - start)
                revision = about.int
                require(revision >= 0)
                val label = ByteArray(about.get().toInt() and 0xff).also { about.get(it) }
                name = Names.decode(label)
                start = about.position()
            }
            val size = plain.size - start
            val limit = if (structured) Limits.STRUCTURED else Limits.TEXT
            require(if (h.kind == Kind.TEXT) size in 1..limit else size == 48)
            val data = plain.copyOfRange(start, plain.size)
            if (structured) require(permits(checkNotNull(sender), saved != null, data))
            if (h.kind == Kind.TEXT) {
                opening = Opening(h.id, checkNotNull(sender), saved == null && !structured,
                    name, revision, data, structured)
            }
            Opened(data, data.takeIf { h.kind == Kind.TEXT && !structured })
        }.getOrNull()
    }

    override fun prepareAdmission(envelope: Envelope): Admission? {
        val opened = opening?.takeIf { it.envelope == envelope.header.id } ?: return null
        val request = if (opened.unsaved) countRequest(opened) else null
        val extra = onAdmit(opened)
        return Admission.all(listOfNotNull(request, extra))
    }

    private fun countRequest(opened: Opening): Admission {
        val index = slotOf(opened.sender.id).takeIf { it >= 0 } ?: requests.indexOfFirst { it == null }
        val old = requests[index]
        val newer = old == null || opened.revision > old.revision
        val next = Unsaved(
            opened.sender, (old?.count ?: 0) + 1,
            if (newer) opened.name else old!!.name, if (newer) opened.revision else old!!.revision,
        )
        return object : Admission {
            override fun persist() = saveUnsaved(index, next)
            override fun committed() { requests[index] = next }
        }
    }

    companion object {
        const val MESSAGES = 10
        const val SENDERS = 8
    }
}

internal class LocalProtection(private val aead: Aead) : Protection {
    private fun aad(name: String) = "OfflineMesh/Database/v1/$name".encodeToByteArray()
    override fun protect(name: String, data: ByteArray): ByteArray = aead.encrypt(data, aad(name))
    override fun recover(name: String, data: ByteArray): ByteArray = aead.decrypt(data, aad(name))
}

/** Creation and restoration are separate so an unreadable keyset never becomes a new identity. */
internal class Vault(
    private val master: Aead,
    private val create: Boolean,
    private val store: Store,
) {
    var localName = "You"
        private set

    private fun key(name: String, parameters: Parameters): KeysetHandle {
        val aad = "OfflineMesh/Keyset/v1/$name".encodeToByteArray()
        val bytes = store.get(name)
        if (!create) return TinkProtoKeysetFormat.parseEncryptedKeyset(checkNotNull(bytes), master, aad, RegistryConfiguration.get())
        check(bytes == null)
        val handle = KeysetHandle.generateNew(parameters, RegistryConfiguration.get())
        store.put(name, TinkProtoKeysetFormat.serializeEncryptedKeyset(handle, master, aad, RegistryConfiguration.get()))
        return handle
    }

    val endpoint = SecureEndpoint(key("hpke", Suite.hpke), key("sign", Suite.signing))
    val protection = LocalProtection(key("storage", Suite.storage).primitive())
    val records = Sealed(store, protection)
    val book = ContactBook(records, endpoint)
    val inbox = Inbox(records)
    val groups = GroupBook(records, endpoint.self)
    val bulletin = Bulletin(records, endpoint, inbox)

    private var signedCard: String? = null
    /** This identity's public card. Signed once per name revision. */
    fun card() = signedCard ?: endpoint.card().also { signedCard = it }

    private fun read(name: String): ByteArray? = store.get(name)?.let { protection.recover(name, it) }
    private fun write(name: String, value: ByteArray) = store.put(name, protection.protect(name, value))

    init {
        read("localName")?.let {
            localName = it.decodeToString()
            // Names set before signed cards existed start at revision 1.
            endpoint.ownName = Names.clean(localName).orEmpty()
            endpoint.ownRevision = read("profileRevision")?.decodeToString()?.toInt() ?: 1
        }
        migrateSlots()
        for (index in 0 until SecureEndpoint.SENDERS) {
            val data = read("unsaved$index") ?: continue
            if (data.isEmpty()) continue
            val input = ByteBuffer.wrap(data)
            val count = input.get().toInt()
            val sender = Contact.fromDescriptor(ByteArray(Contact.DESCRIPTOR).also { input.get(it) })
            // Records written before names were carried end after the descriptor.
            val revision = if (input.hasRemaining()) input.int else 0
            val name = ByteArray(input.remaining()).also { input.get(it) }.decodeToString()
            if (sender.id !in endpoint.contacts) endpoint.restore(index, Unsaved(sender, count, name, revision))
        }
        endpoint.saveUnsaved = { index, value ->
            val data = value?.let {
                val name = it.name.encodeToByteArray()
                ByteBuffer.allocate(5 + Contact.DESCRIPTOR + name.size).put(it.count.toByte())
                    .put(it.contact.descriptor).putInt(it.revision).put(name).array()
            } ?: byteArrayOf()
            write("unsaved$index", data)
        }
        endpoint.onAdmit = ::admit
        endpoint.member = groups::peer
        endpoint.permits = groups::permits
    }

    /**
     * Builds up to 0.5.0 stored four numbered contact slots. Move them to identity records and empty
     * the slots. The caller's transaction makes this all or nothing, and conversations are already
     * keyed by identity.
     */
    private fun migrateSlots() {
        for (slot in 1..4) {
            val qr = read("pin$slot")?.decodeToString() ?: continue
            if (qr.isEmpty()) continue
            val contact = Contact.parse(qr)
            val alias = read("name$slot")?.decodeToString().orEmpty()
            if (book[contact.id] == null) {
                book.adopt(Person(contact, alias = alias, fallback = if (alias.isEmpty()) "Contact $slot" else ""))
            }
            write("pin$slot", byteArrayOf())
            write("name$slot", byteArrayOf())
        }
    }

    /** Effects of a new text that commit with it: a newer advertised name and an unread entry. */
    private fun admit(opened: Opening): Admission? {
        val person = book[opened.sender.id]
        val rename = if (person?.saved != true || opened.revision <= person.revision) null
            else object : Admission {
                override fun persist() = book.advertise(person.id, opened.name, opened.revision)
                override fun committed() = Unit
            }
        if (opened.structured) {
            val change = groups.admission(opened.sender, opened.data, person?.display ?: opened.name)
            val unread = change?.arrival?.let { inbox.arrival(opened.envelope, it) }
            return Admission.all(listOfNotNull(rename, change?.admission, unread))
        }
        // Anyone can choose any name, so a stranger's is never shown as if it were a contact's.
        val title = if (!opened.unsaved) checkNotNull(person).display
            else "Message request · " + opened.name.ifEmpty { Names.short(opened.sender.id) } + " (unverified)"
        val unread = inbox.arrival(opened.envelope, Arrival(
            "chat/${stableItemKey(opened.sender.id)}",
            if (opened.unsaved) Category.REQUEST else Category.PRIVATE,
            title, opened.data.decodeToString(), person?.muted == true,
        ))
        return Admission.all(listOfNotNull(rename, unread))
    }

    fun renameSelf(alias: String) {
        val name = Names.clean(alias) ?: throw Refused("That name cannot be used")
        if (name == localName) return
        val revision = endpoint.ownRevision + 1
        write("localName", name.encodeToByteArray())
        write("profileRevision", revision.toString().encodeToByteArray())
        localName = name
        endpoint.ownName = name
        endpoint.ownRevision = revision
        signedCard = null
    }
}
