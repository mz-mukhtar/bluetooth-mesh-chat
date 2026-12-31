package org.offlinemesh.chat

import com.google.crypto.tink.*
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.*
import org.offlinemesh.core.MeshFrame.*
import kotlin.random.Random

class SecurityTest {
    @Test fun syntheticBoundaryRejectsPersonalDrafts() {
        assertTrue(DevelopmentMessagePolicy.permits("fixture-0001"))
        assertFalse(DevelopmentMessagePolicy.permits("hello"))
        assertFalse(DevelopmentMessagePolicy.permits("fixture-0001 extra"))
    }

    private val privateB = KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get())
    private fun endpoint(key: KeysetHandle = KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get())) =
        SecureEndpoint(key, KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()))
    private val a = endpoint()
    private val b = endpoint(privateB)
    private val c = endpoint()
    private val net = Network(listOf(a, b, c))
    private val sender = net.routers.first()
    private val recipient = net.routers.last()

    init {
        a.pin(1, Contact.parse(c.self.qr), null) {}
        c.pin(1, Contact.parse(a.self.qr), null) {}
    }

    private fun reject(block: () -> Unit) = assertTrue(runCatching(block).isFailure)

    @Test fun relayCannotDecryptEvenWhenGivenExactContext() {
        net.send()
        net.run(0 to 1)
        val copy = net.restart(1).entries.single()
        val sealed = copy.envelope!!
        assertNull(copy.history)
        assertFalse(copy.encode().decodeToString().contains("fixture-0001"))
        assertNull(b.open(sealed))
        reject { privateB.primitive<HybridDecrypt>().decrypt(sealed.body.bytes(), Suite.context(sealed.header)) }
        net.routers[1] = net.restart(1)
        net.run(1 to 2)
        assertFalse(sender.entries.first().delivered)
        assertEquals("fixture-0001", recipient.entries.first().history!!.bytes().decodeToString())
        net.run(1 to 0)
        assertTrue(net.restart(0).entries.first().delivered)
        assertEquals(2, recipient.entries.first().hops)
    }

    @Test fun secureDirectAndExactlyOnceReceipt() {
        net.send()
        net.run(0 to 1, 0 to 2, 1 to 2)
        assertEquals(listOf(0 to 2, 2 to 0), net.trace)
        val receipt = recipient.entries.single { it.box == Box.OUT }.envelope!!
        assertTrue(net.restart(0).receive(c.identity, Transfer(receipt, 1, 0)) is Reject)
        val restarted = net.restart(2)
        assertTrue(restarted.receive(a.identity, Transfer(sender.entries.first().envelope!!, 1, 0)) is Commit)
        assertEquals(2, restarted.entries.size)
        assertFalse(restarted.entries.any { it.pending })
        assertEquals(1, sender.entries.count { it.box == Box.OUT })
    }

    @Test fun replacingPinSuspendsOldOutboxIncludingOutstandingOffers() {
        net.send()
        val offer = sender.next(listOf(net.neighbor(1)))!!.frame as Offer
        a.pin(1, b.self, c.identity) {}
        assertNull(sender.receive(b.identity, Request(offer.id)))
        net.advance(60_000)
        assertNull(sender.next(listOf(net.neighbor(2), net.neighbor(1))))
        assertFalse(sender.entries.single().delivered)
    }

    @Test fun unknownSelfWrongAndChangedContacts() {
        reject { net.send(1) }
        reject { a.pin(2, a.self, null) {} }
        reject { a.pin(1, b.self, null) {} }
        net.send()
        val value = sender.entries.single().envelope!!
        assertNull(b.open(value))
        c.pin(1, b.self, a.identity) {}
        assertNull(c.open(value))
        c.pin(1, a.self, b.identity) {}
        assertNotNull(c.open(value))
        reject { c.pin(1, b.self, a.identity) { error("Write failed") } }
        assertNotNull(c.open(value))
    }

    @Test fun qrImageRoundTrip() {
        val pixels = qrPixels(a.self.qr, 720)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(720, 720, pixels)))
        assertEquals(a.identity, Contact.parse(QRCodeReader().decode(bitmap).text).id)
    }

    @Test fun canonicalSigningAndContextVectors() {
        val h = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { it.toByte() }),
            Id(ByteArray(32) { 17 }), Id(ByteArray(32) { 34 }), 1000)
        fun digest(bytes: ByteArray) = Id.digest(bytes).fingerprint().replace(" ", "")
        assertEquals("65ad3c21b583d8e02e842956f6f8ec0540de55945e9e0fb6f3720c738b48cc22", digest(h.encode()))
        assertEquals("b8b45018ad5056de7cabd1e35c18a550dfef147741944de39809f73be8ee36fe", digest(Suite.context(h)))
        assertEquals("1309832007b37983630f627b11262bba09efb16f6e9a112b91f4c74f68496b58",
            digest(Suite.signed(h, byteArrayOf(1, 2, 3))))
    }

    @Test fun wrongHpkeContextRejectedWithValidSignature() {
        val key = KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get())
        val other = SecureEndpoint(privateB, key)
        c.pin(2, other.self, null) {}
        val h = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16)), other.identity, c.identity, net.wall)
        val ciphertext = c.self.encrypt.encrypt(byteArrayOf(0, 65), Suite.context(h.copy(maxLinks = 1)))
        val signature = key.primitive<PublicKeySign>().sign(Suite.signed(h, ciphertext))
        assertNull(c.open(Envelope(h, Id(ciphertext), Id(signature))))
    }

    @Test fun canonicalQrAndMalformedDescriptors() {
        val qr = a.self.qr
        assertEquals(a.identity, Contact.parse(qr).id)
        for (i in qr.indices) reject { Contact.parse(qr.replaceRange(i, i + 1, if (qr[i] == 'A') "B" else "A")) }
        reject { Contact.parse(qr + "x".repeat(8192)) }
    }

    @Test fun protectedRestartPinsKeyLossAndRowBinding() {
        fun master() = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val key = master()
        val records = mutableMapOf<String, ByteArray>()
        val first = Vault(key, true, records::get) { n, bytes -> records[n] = bytes }
        first.pin(1, c.self, null)
        first.rename(1, "Test contact")
        first.renameSelf("Test device")
        val second = Vault(key, false, records::get) { _, _ -> fail() }
        assertEquals(first.endpoint.identity, second.endpoint.identity)
        assertEquals(c.identity, second.endpoint.contacts[1]!!.id)
        assertEquals("Test contact", second.names[1])
        assertEquals("Test device", second.localName)
        val body = "fixture-0001".encodeToByteArray()
        val row = first.protection.protect("row", body)
        assertFalse(row.decodeToString().contains("fixture-0001"))
        assertArrayEquals(body, second.protection.recover("row", row))
        reject { second.protection.recover("other", row) }
        reject { Vault(master(), false, records::get) { _, _ -> fail() } }
        records.remove("hpke")
        reject { Vault(key, false, records::get) { _, _ -> fail() } }
    }

    @Test fun tamperEveryFieldAndParserFuzz() {
        net.send()
        val e = sender.entries.single().envelope!!
        val encoded = e.encode()
        for (i in encoded.indices) {
            val changed = encoded.copyOf()
            changed[i] = (changed[i].toInt() xor 1).toByte()
            Envelope.decode(changed)?.let { assertNull(c.open(it)) }
        }
        val rng = Random(418)
        repeat(2000) { assertNull(Envelope.decode(rng.nextBytes(rng.nextInt(2300)))) }
        reject { sender.enqueue(c.identity, ByteArray(1025)) }
        val lab = Envelope(e.header.copy(profile = Profile.MESH_LAB), Id(byteArrayOf(1)), Id(byteArrayOf()))
        assertTrue(recipient.receive(a.identity, Transfer(lab, 1, 0)) is Reject)
        assertTrue(net.routers[1].receive(a.identity, Transfer(lab, 1, 0)) is Reject)
    }

    @Test fun forgedReceiptWrongSignerDigestIdAddressAndReplay() {
        net.send()
        val original = sender.entries.single()
        val payload = original.id.bytes() + original.digest.bytes()
        val h = Header(Profile.SECURE, Kind.RECEIPT, Id(ByteArray(16) { 44 }), c.identity, a.identity, net.wall)
        val signed = c.seal(h, payload)
        a.pin(2, b.self, null) {}
        b.pin(1, a.self, null) {}
        c.pin(2, b.self, null) {}
        val wrong = listOf(
            b.seal(h.copy(origin = b.identity), payload),
            c.seal(h, ByteArray(16) + original.digest.bytes()),
            c.seal(h, original.id.bytes() + ByteArray(32)),
            Envelope(h, signed.body, Id(ByteArray(64))),
        )
        for (value in wrong) {
            assertTrue(sender.receive(b.identity, Transfer(value, 1, 0)) is Reject)
            assertFalse(sender.entries.single().delivered)
        }
        b.pin(2, c.self, null) {}
        val misaddressed = c.seal(h.copy(destination = b.identity), payload)
        assertTrue(net.routers[1].receive(c.identity, Transfer(misaddressed, 1, 0)) is Reject)
        assertNull(a.open(misaddressed))
        assertFalse(sender.entries.single().delivered)
        assertTrue(sender.receive(b.identity, Transfer(signed, 2, 0)) is Commit)
        val replay = c.seal(h.copy(id = Id(ByteArray(16) { 45 })), payload)
        assertTrue(sender.receive(c.identity, Transfer(replay, 1, 0)) is Reject)
        assertEquals(1, sender.entries.count { it.delivered })
    }
}
