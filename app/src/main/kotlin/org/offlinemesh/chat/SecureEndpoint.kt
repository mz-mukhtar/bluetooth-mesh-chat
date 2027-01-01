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
internal data class Unsaved(val contact: Contact, val count: Int)

private const val INTRODUCED = 0x80

internal class SecureEndpoint(decryption: KeysetHandle, signing: KeysetHandle) : Endpoint {
    val self = Contact.local(decryption, signing)
    override val identity = self.id
    override val profile = Profile.SECURE
    private val decrypt = decryption.primitive<HybridDecrypt>()
    private val sign = signing.primitive<PublicKeySign>()
    private val pins = mutableMapOf<Int, Contact>()
    val contacts get() = pins.toMap()
    private val requests = arrayOfNulls<Unsaved>(SENDERS)
    val unsaved get() = requests.filterNotNull()
    var saveUnsaved: (Int, Unsaved?) -> Unit = { _, _ -> }
    private var opening: Contact? = null

    private fun slotOf(id: Id) = requests.indexOfFirst { it?.contact?.id == id }

    fun restore(index: Int, value: Unsaved) { requests[index] = value }

    fun forget(id: Id) {
        val index = slotOf(id)
        if (index < 0) return
        saveUnsaved(index, null)
        requests[index] = null
    }

    fun pin(slot: Int, candidate: Contact, replacing: Id?, persist: () -> Unit) {
        require(slot in 1..4 && candidate.id != identity)
        require(pins[slot]?.id == replacing)
        require(pins.none { it.key != slot && it.value.id == candidate.id })
        persist()
        pins[slot] = candidate
        forget(candidate.id)
    }

    fun remove(slot: Int, expected: Id, persist: () -> Unit) {
        require(pins[slot]?.id == expected)
        persist()
        pins.remove(slot)
    }

    override fun pinned(destination: Id) = pins.values.any { it.id == destination }

    override fun answerable(destination: Id) = pinned(destination) || slotOf(destination) >= 0

    override fun seal(header: Header, payload: ByteArray): Envelope {
        require(header.profile == profile && header.origin == identity)
        // Texts go to saved contacts only. A receipt may also answer an unsaved sender.
        val recipient = pins.values.singleOrNull { it.id == header.destination }
            ?: checkNotNull(
                if (header.kind != Kind.RECEIPT) null
                else requests.getOrNull(slotOf(header.destination))?.contact
                    ?: opening?.takeIf { it.id == header.destination },
            )
        require(if (header.kind == Kind.TEXT) payload.size in 1..Limits.TEXT else payload.size == 48)
        val plain = if (header.kind == Kind.TEXT) {
            byteArrayOf((INTRODUCED or header.kind.ordinal).toByte()) + self.descriptor + payload
        } else {
            byteArrayOf(header.kind.ordinal.toByte()) + payload
        }
        val encrypted = recipient.encrypt.encrypt(plain, Suite.context(header))
        return Envelope(header, Id(encrypted), Id(sign.sign(Suite.signed(header, encrypted))))
    }

    override fun open(envelope: Envelope): ByteArray? {
        opening = null
        val h = envelope.header
        if (h.profile != profile || h.destination != identity) return null
        val saved = pins.values.singleOrNull { it.id == h.origin }
        return runCatching {
            val body = envelope.body.bytes()
            fun verify(sender: Contact) =
                sender.verify.verify(envelope.signature.bytes(), Suite.signed(h, body))
            // A saved key is checked before decryption. An unsaved key is only known after it.
            if (saved != null) verify(saved) else require(h.kind == Kind.TEXT)
            val plain = decrypt.decrypt(body, Suite.context(h))
            require(plain.isNotEmpty())
            val first = plain[0].toInt() and 0xff
            require(first and INTRODUCED.inv() == h.kind.ordinal)
            var start = 1
            if (first and INTRODUCED != 0) {
                require(h.kind == Kind.TEXT && plain.size > 1 + Contact.DESCRIPTOR)
                val sender = Contact.fromDescriptor(plain.copyOfRange(1, 1 + Contact.DESCRIPTOR))
                require(sender.id == h.origin)
                start += Contact.DESCRIPTOR
                if (saved == null) {
                    verify(sender)
                    val known = requests.getOrNull(slotOf(sender.id))
                    require(if (known != null) known.count < MESSAGES else requests.any { it == null })
                    opening = sender
                }
            } else {
                require(saved != null)
            }
            val size = plain.size - start
            require(if (h.kind == Kind.TEXT) size in 1..Limits.TEXT else size == 48)
            plain.copyOfRange(start, plain.size)
        }.getOrNull()
    }

    override fun prepareAdmission(envelope: Envelope): Admission? {
        val sender = opening?.takeIf { it.id == envelope.header.origin } ?: return null
        val index = slotOf(sender.id).takeIf { it >= 0 } ?: requests.indexOfFirst { it == null }
        val next = Unsaved(sender, (requests[index]?.count ?: 0) + 1)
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
    private val read: (String) -> ByteArray?,
    private val write: (String, ByteArray) -> Unit,
) {
    var localName = "You"
        private set
    val names = mutableMapOf<Int, String>()
    private fun key(name: String, parameters: Parameters): KeysetHandle {
        val aad = "OfflineMesh/Keyset/v1/$name".encodeToByteArray()
        val bytes = read(name)
        if (!create) return TinkProtoKeysetFormat.parseEncryptedKeyset(checkNotNull(bytes), master, aad, RegistryConfiguration.get())
        check(bytes == null)
        val handle = KeysetHandle.generateNew(parameters, RegistryConfiguration.get())
        write(name, TinkProtoKeysetFormat.serializeEncryptedKeyset(handle, master, aad, RegistryConfiguration.get()))
        return handle
    }

    val endpoint = SecureEndpoint(key("hpke", Suite.hpke), key("sign", Suite.signing))
    val protection = LocalProtection(key("storage", Suite.storage).primitive())

    init {
        read("localName")?.let { localName = protection.recover("localName", it).decodeToString() }
        for (slot in 1..4) {
            val name = "pin$slot"
            val saved = read(name) ?: continue
            val encoded = protection.recover(name, saved).decodeToString()
            if (encoded.isEmpty()) continue
            val contact = Contact.parse(encoded)
            endpoint.pin(slot, contact, null) {}
            read("name$slot")?.let {
                val alias = protection.recover("name$slot", it).decodeToString()
                if (alias.isNotEmpty()) names[slot] = alias
            }
        }
        for (index in 0 until SecureEndpoint.SENDERS) {
            val name = "unsaved$index"
            val data = protection.recover(name, read(name) ?: continue)
            if (data.isEmpty()) continue
            val sender = Contact.fromDescriptor(data.copyOfRange(1, data.size))
            if (!endpoint.pinned(sender.id)) endpoint.restore(index, Unsaved(sender, data[0].toInt()))
        }
        endpoint.saveUnsaved = { index, value ->
            val name = "unsaved$index"
            val data = value?.let { byteArrayOf(it.count.toByte()) + it.contact.descriptor } ?: byteArrayOf()
            write(name, protection.protect(name, data))
        }
    }

    fun pin(slot: Int, candidate: Contact, replacing: Id?) {
        endpoint.pin(slot, candidate, replacing) {
            val name = "pin$slot"
            write(name, protection.protect(name, candidate.qr.encodeToByteArray()))
            if (replacing != null && replacing != candidate.id) {
                write("name$slot", protection.protect("name$slot", byteArrayOf()))
            }
        }
        if (replacing != null && replacing != candidate.id) names.remove(slot)
    }

    fun ignore(sender: Id) = endpoint.forget(sender)

    fun rename(slot: Int, alias: String) {
        require(endpoint.contacts[slot] != null && alias.length in 1..40 && alias.none { it.isISOControl() })
        val name = "name$slot"
        write(name, protection.protect(name, alias.encodeToByteArray()))
        names[slot] = alias
    }

    fun renameSelf(alias: String) {
        require(alias.length in 1..40 && alias.none { it.isISOControl() })
        write("localName", protection.protect("localName", alias.encodeToByteArray()))
        localName = alias
    }

    fun remove(slot: Int, expected: Id) {
        endpoint.remove(slot, expected) {
            val name = "pin$slot"
            write(name, protection.protect(name, byteArrayOf()))
            write("name$slot", protection.protect("name$slot", byteArrayOf()))
        }
        names.remove(slot)
    }
}
