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
import java.util.UUID
import kotlin.random.Random

class SecurityTest {
    @Test fun fullIdKeysDoNotCollideWhenArrayHashesDo() {
        val first = ByteArray(16)
        val second = first.copyOf().apply { this[14] = 1; this[15] = (-31).toByte() }
        assertEquals(Id(first).hashCode(), Id(second).hashCode())
        assertNotEquals(stableItemKey(Id(first)), stableItemKey(Id(second)))
    }

    @Test fun ignoredUnknownSenderStillReceivesAlreadySealedReceipt() {
        c.distrust(a.identity)
        val id = sender.enqueue(c.identity, "fixture-0001".encodeToByteArray())
        val transfer = sender.next(listOf(net.neighbor(2)))!!.frame as Transfer
        assertTrue(recipient.receive(a.identity, transfer) is Commit)
        assertEquals(1, c.unsaved.size)
        c.forget(a.identity)
        assertTrue(c.unsaved.isEmpty())
        assertTrue(recipient.next(listOf(net.neighbor(0)))?.frame is Transfer)
        assertFalse(sender.entries.single { it.id == id }.delivered)
    }
    @Test fun customDraftValidationUsesExactUtf8Bytes() {
        val texts = listOf("Hello 123!?", "Line one\n  line two  ", "ሰላም እንዴት ነህ", "مرحبا بالعالم", "👋🏽😀 مرحبا ሰላም")
        for (text in texts) assertArrayEquals(text.encodeToByteArray(),
            DevelopmentMessagePolicy.validate(text).bytes)
        assertEquals(1024, DevelopmentMessagePolicy.validate("x".repeat(1024)).size)
        assertFalse(DevelopmentMessagePolicy.validate("😀".repeat(257)).valid)
        assertFalse(DevelopmentMessagePolicy.validate("   \n\t").valid)
        assertFalse(DevelopmentMessagePolicy.validate("").valid)
        assertFalse(DevelopmentMessagePolicy.validate("bad\uD800").valid)
    }

    @Test fun secureCustomUnicodeRoundTripAndAuthenticatedReceipt() {
        val text = "  ሰላም\nمرحبا 👋🏽  "
        val id = sender.enqueue(c.identity, checkNotNull(DevelopmentMessagePolicy.validate(text).bytes))
        net.run(0 to 2, 2 to 0)
        assertEquals(text, recipient.entries.single { it.id == id }.history!!.bytes().decodeToString())
        assertTrue(sender.entries.single { it.id == id }.delivered)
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
        a.trust(Contact.parse(c.self.qr))
        c.trust(Contact.parse(a.self.qr))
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
        // A replayed receipt changes nothing. It is acknowledged so that its carrier stops offering it.
        val replayed = net.restart(0)
        val before = replayed.entries
        assertTrue(replayed.receive(c.identity, Transfer(receipt, 1, 0)) is Commit)
        assertEquals(before, replayed.entries)
        val restarted = net.restart(2)
        assertTrue(restarted.receive(a.identity, Transfer(sender.entries.first().envelope!!, 1, 0)) is Commit)
        assertEquals(2, restarted.entries.size)
        assertFalse(restarted.entries.any { it.pending })
        assertEquals(1, sender.entries.count { it.box == Box.OUT })
    }

    @Test fun replacingPinSuspendsOldOutboxIncludingOutstandingOffers() {
        net.send()
        val offer = sender.next(listOf(net.neighbor(1)))!!.frame as Offer
        // Replacing a contact's key distrusts the old identity and trusts the new one.
        a.distrust(c.identity)
        a.trust(b.self)
        assertNull(sender.receive(b.identity, Request(offer.id)))
        net.advance(60_000)
        assertNull(sender.next(listOf(net.neighbor(2), net.neighbor(1))))
        assertFalse(sender.entries.single().delivered)
    }

    @Test fun unknownSelfWrongAndChangedContacts() {
        reject { net.send(1) }
        reject { a.trust(a.self) }
        net.send()
        val value = sender.entries.single().envelope!!
        assertNull(b.open(value))
        c.distrust(a.identity)
        c.trust(b.self)
        // A replaced contact is no longer trusted. Its text is only accepted as an unsaved sender's.
        assertNotNull(c.open(value))
        assertFalse(c.pinned(a.identity))
        c.distrust(b.identity)
        c.trust(a.self)
        assertNotNull(c.open(value))
        c.blocked.add(a.identity)
        assertNull(c.open(value))
        assertFalse(c.pinned(a.identity))
        assertFalse(c.answerable(a.identity))
    }

    private var session = 0L
    private fun reconnectAndSend() {
        net.advance(301_000)
        var frame: MeshFrame? =
            sender.next(listOf(Neighbor(c.identity, UUID(1, ++session), false)))?.frame ?: return
        var to = 2
        while (frame != null) {
            val from = 2 - to
            frame = net.routers[to].receive(net.node(from), frame)
            to = from
        }
    }

    @Test fun unsavedSenderIsAcceptedTenTimesThenHeldUntilSaved() {
        c.distrust(a.identity)
        repeat(11) {
            net.send()
            net.advance(5000)
            net.run(0 to 2)
        }
        assertEquals(10, sender.entries.count { it.box == Box.OUT && it.delivered })
        assertEquals(10, c.unsaved.single().count)
        assertEquals(10, recipient.entries.count { it.box == Box.IN })
        reject { recipient.enqueue(a.identity, "fixture-0001".encodeToByteArray()) }
        repeat(12) { reconnectAndSend() }
        val held = sender.entries.single { it.box == Box.OUT && !it.delivered }
        // Direct attempts continue at a bounded hourly pace after relay's eight-attempt cap.
        assertTrue(held.attempts.values.single().total in Limits.TRIES..Limits.DIRECT_TRIES)
        c.trust(a.self)
        c.forget(a.identity)
        assertTrue(c.unsaved.isEmpty())
        // The new policy deliberately slows attempts after the eighth; wait for that cooldown.
        net.advance(3_600_000)
        net.run(0 to 2) // The stable link carries the held text and receipt.
        assertEquals(11, sender.entries.count { it.box == Box.OUT && it.delivered })
    }

    private fun text(from: SecureEndpoint, to: Contact, number: Int): Envelope {
        from.trust(to)
        val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { number.toByte() }),
            from.identity, to.id, net.wall)
        return from.seal(header, "fixture-0001".encodeToByteArray())
    }

    @Test fun onlyEightUnsavedSendersAreKept() {
        c.distrust(a.identity)
        repeat(8) {
            val envelope = text(endpoint(), c.self, it)
            assertNotNull(c.open(envelope))
            c.prepareAdmission(envelope)!!.let { it.persist(); it.committed() }
        }
        val ninth = text(endpoint(), c.self, 9)
        assertNull(c.open(ninth))
        c.forget(c.unsaved.first().contact.id)
        assertNotNull(c.open(ninth))
    }

    @Test fun unsavedSenderCannotBorrowAnotherIdentity() {
        c.distrust(a.identity)
        val attacker = KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get())
        val header = Header(Profile.SECURE, Kind.TEXT, Id(ByteArray(16) { 7 }), a.identity, c.identity, net.wall)
        fun forged(plain: ByteArray): Envelope {
            val body = c.self.encrypt.encrypt(plain, Suite.context(header))
            return Envelope(header, Id(body), Id(attacker.primitive<PublicKeySign>().sign(Suite.signed(header, body))))
        }
        val words = "fixture-0001".encodeToByteArray()
        val flag = byteArrayOf(0x80.toByte())
        assertNull(c.open(forged(flag + a.self.descriptor + words))) // Right key shown, wrong signer.
        assertNull(c.open(forged(flag + b.self.descriptor + words))) // Descriptor is not the origin.
        assertNull(c.open(forged(byteArrayOf(0) + words))) // No descriptor from an unsaved sender.
        assertTrue(c.unsaved.isEmpty())
    }

    @Test fun unsavedSenderSurvivesRestartAndSavingClearsIt() {
        val master = KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()
        val store = MemoryStore()
        val first = Vault(master, true, store)
        val from = endpoint()
        val envelope = text(from, first.endpoint.self, 1)
        assertNotNull(first.endpoint.open(envelope))
        first.endpoint.prepareAdmission(envelope)!!.let { it.persist(); it.committed() }
        val second = Vault(master, false, store)
        assertEquals(1, second.endpoint.unsaved.single().count)
        assertEquals(from.identity, second.endpoint.unsaved.single().contact.id)
        second.book.save(from.self, null)
        val third = Vault(master, false, store)
        assertTrue(third.endpoint.unsaved.isEmpty())
        assertTrue(third.endpoint.pinned(from.identity))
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
        c.trust(other.self)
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
        val store = MemoryStore()
        val first = Vault(key, true, store)
        first.book.save(c.self, "Test contact")
        first.renameSelf("Test device")
        store.failWrites = true // Reopening must not write anything.
        val second = Vault(key, false, store)
        assertEquals(first.endpoint.identity, second.endpoint.identity)
        assertEquals(c.identity, second.endpoint.contacts[c.identity]!!.id)
        assertEquals("Test contact", second.book[c.identity]!!.alias)
        assertEquals("Test device", second.localName)
        val body = "fixture-0001".encodeToByteArray()
        val row = first.protection.protect("row", body)
        assertFalse(row.decodeToString().contains("fixture-0001"))
        assertArrayEquals(body, second.protection.recover("row", row))
        reject { second.protection.recover("other", row) }
        reject { Vault(master(), false, store) }
        store.values.remove("hpke")
        reject { Vault(key, false, store) }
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
        a.trust(b.self)
        b.trust(a.self)
        c.trust(b.self)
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
        b.trust(c.self)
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
