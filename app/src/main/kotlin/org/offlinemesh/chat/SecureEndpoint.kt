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
    private val descriptor = byteArrayOf(1, 1, 32) + encryption + byteArrayOf(1, 32) + signing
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

internal class SecureEndpoint(decryption: KeysetHandle, signing: KeysetHandle) : Endpoint {
    val self = Contact.local(decryption, signing)
    override val identity = self.id
    override val profile = Profile.SECURE
    private val decrypt = decryption.primitive<HybridDecrypt>()
    private val sign = signing.primitive<PublicKeySign>()
    private val pins = mutableMapOf<Int, Contact>()
    val contacts get() = pins.toMap()

    fun pin(slot: Int, candidate: Contact, replacing: Id?, persist: () -> Unit) {
        require(slot in 1..4 && candidate.id != identity)
        require(pins[slot]?.id == replacing)
        require(pins.none { it.key != slot && it.value.id == candidate.id })
        persist()
        pins[slot] = candidate
    }

    fun remove(slot: Int, expected: Id, persist: () -> Unit) {
        require(pins[slot]?.id == expected)
        persist()
        pins.remove(slot)
    }

    override fun pinned(destination: Id) = pins.values.any { it.id == destination }

    override fun seal(header: Header, payload: ByteArray): Envelope {
        require(header.profile == profile && header.origin == identity)
        val recipient = pins.values.single { it.id == header.destination }
        require(if (header.kind == Kind.TEXT) payload.size in 1..Limits.TEXT else payload.size == 48)
        val plain = byteArrayOf(header.kind.ordinal.toByte()) + payload
        val encrypted = recipient.encrypt.encrypt(plain, Suite.context(header))
        return Envelope(header, Id(encrypted), Id(sign.sign(Suite.signed(header, encrypted))))
    }

    override fun open(envelope: Envelope): ByteArray? {
        val h = envelope.header
        if (h.profile != profile || h.destination != identity) return null
        val sender = pins.values.singleOrNull { it.id == h.origin } ?: return null
        return runCatching {
            val body = envelope.body.bytes()
            sender.verify.verify(envelope.signature.bytes(), Suite.signed(h, body))
            val plain = decrypt.decrypt(body, Suite.context(h))
            require(plain.isNotEmpty() && plain[0].toInt() == h.kind.ordinal)
            require(if (h.kind == Kind.TEXT) plain.size in 2..1025 else plain.size == 49)
            plain.copyOfRange(1, plain.size)
        }.getOrNull()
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
