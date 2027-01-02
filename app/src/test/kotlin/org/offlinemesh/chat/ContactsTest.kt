package org.offlinemesh.chat

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.*

internal fun masterKey(): Aead =
    KeysetHandle.generateNew(Suite.storage, RegistryConfiguration.get()).primitive<Aead>()

internal fun phone(name: String = "", store: MemoryStore = MemoryStore()): Vault =
    Vault(masterKey(), true, store).also { if (name.isNotEmpty()) it.renameSelf(name) }

internal fun endpointOnly() = SecureEndpoint(
    KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
    KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get()),
)

class IdentityCardTest {
    private fun rejected(text: String) = assertTrue(text.take(12), runCatching { IdentityCard.parse(text) }.isFailure)

    @Test fun signedCardCarriesUnicodeNameWithoutChangingIdentity() {
        for (name in listOf("Abebe", "ሰላም ልጅ", "مريم", "Sam 👋🏽")) {
            val vault = phone(name)
            val scanned = IdentityCard.parse(vault.card())
            assertEquals(vault.endpoint.identity, scanned.contact.id)
            assertEquals(name, scanned.name)
            assertTrue(scanned.signed)
        }
        val vault = phone("First")
        val first = IdentityCard.parse(vault.card())
        vault.renameSelf("Second")
        val second = IdentityCard.parse(vault.card())
        assertEquals(first.contact.id, second.contact.id)
        assertEquals(first.revision + 1, second.revision)
        assertEquals("Second", second.name)
    }

    @Test fun alteredOversizedAndUnsupportedCardsAreRejected() {
        val card = phone("Card owner").card()
        for (i in card.indices) {
            val changed = card.replaceRange(i, i + 1, if (card[i] == 'A') "B" else "A")
            rejected(changed)
        }
        rejected(card.dropLast(4))
        rejected(card + "AAAA")
        rejected(card + "x".repeat(4096))
        rejected("OM3." + card.substring(4))
        rejected("")
    }

    @Test fun versionOneCodesStillScanWithoutAName() {
        val contact = phone().endpoint.self
        val scanned = IdentityCard.parse(contact.qr)
        assertEquals(contact.id, scanned.contact.id)
        assertEquals("", scanned.name)
        assertFalse(scanned.signed)
    }

    @Test fun cardSurvivesTheQrImage() {
        val card = phone("ሰላም".repeat(10)).card()
        val pixels = qrPixels(card, 720)
        val bitmap = com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(
            com.google.zxing.RGBLuminanceSource(720, 720, pixels)))
        assertEquals(card, com.google.zxing.qrcode.QRCodeReader().decode(bitmap).text)
    }

    @Test fun nameRulesRejectSpoofingAndOversizedInput() {
        assertEquals("Amy", Names.clean("  Amy  "))
        for (bad in listOf("", "   ", "a\nb", "a\u0000", "abc\u202Edcb", "x\u2066y", "bad\uD800",
            "x".repeat(41), "😀".repeat(40))) assertNull(bad, Names.clean(bad))
        assertNotNull(Names.clean("ሰ".repeat(40)))
        assertThrows(Refused::class.java) { phone().renameSelf("a\u202Eb") }
    }
}

class ContactBookTest {
    @Test fun rescanningUpdatesTheRecordAndKeepsTheLocalAlias() {
        val vault = phone()
        val other = phone("Original")
        val card = IdentityCard.parse(other.card())
        vault.book.save(card.contact, "My friend", card.name, card.revision)
        other.renameSelf("Renamed")
        val newer = IdentityCard.parse(other.card())
        vault.book.save(newer.contact, "", newer.name, newer.revision)
        val person = vault.book.saved.single()
        assertEquals("My friend", person.display)
        assertEquals("Renamed", person.advertised)
        // An older card cannot roll the advertised name back.
        vault.book.save(card.contact, null, card.name, card.revision)
        assertEquals("Renamed", vault.book.saved.single().advertised)
        vault.book.rename(person.id, "")
        assertEquals("Renamed", vault.book[person.id]!!.display)
    }

    @Test fun contactsAreLimitedTo256AndSurviveReopen() {
        val master = masterKey()
        val store = MemoryStore()
        val vault = Vault(master, true, store)
        val others = List(Capacity.CONTACTS + 1) { endpointOnly().self }
        others.take(Capacity.CONTACTS).forEach { vault.book.save(it, null) }
        assertThrows(Refused::class.java) { vault.book.save(others.last(), null) }
        vault.book.save(others.first(), "Still editable")
        val reopened = Vault(master, false, store)
        assertEquals(Capacity.CONTACTS, reopened.book.saved.size)
        assertEquals(Capacity.CONTACTS, reopened.endpoint.contacts.size)
        reopened.book.remove(others.first().id)
        reopened.book.save(others.last(), null)
        assertEquals(Capacity.CONTACTS, reopened.book.saved.size)
    }

    @Test fun ownCardIsRefusedAndReplacingAKeyIsExplicit() {
        val vault = phone()
        assertThrows(Refused::class.java) { vault.book.save(vault.endpoint.self, null) }
        val old = endpointOnly().self
        val replacement = endpointOnly().self
        vault.book.save(old, "Dawit")
        // A matching name alone keeps both identities.
        vault.book.save(replacement, null, "Dawit", 1)
        assertEquals(2, vault.book.saved.size)
        vault.book.remove(replacement.id)
        vault.book.save(replacement, null, replacing = old.id)
        assertEquals(replacement.id, vault.book.saved.single().id)
        assertEquals("Dawit", vault.book.saved.single().alias)
        assertFalse(vault.endpoint.pinned(old.id))
    }

    @Test fun failedWriteChangesNoTrust() {
        val store = MemoryStore()
        val vault = Vault(masterKey(), true, store)
        val other = endpointOnly().self
        store.failWrites = true
        assertTrue(runCatching { vault.book.save(other, null) }.isFailure)
        assertFalse(vault.endpoint.pinned(other.id))
        assertTrue(vault.book.people.isEmpty())
    }

    @Test fun blockedIdentityIsRefusedUntilUnblocked() {
        val master = masterKey()
        val store = MemoryStore()
        val receiver = Vault(master, true, store)
        val sender = phone("Sender")
        sender.book.save(receiver.endpoint.self, null)
        val net = Network(listOf(sender.endpoint, receiver.endpoint))
        net.routers[0].enqueue(receiver.endpoint.identity, "first".encodeToByteArray())
        net.run(0 to 1)
        val request = receiver.endpoint.unsaved.single()
        assertEquals("Sender", request.name)
        receiver.book.block(request.contact.id, request.contact, request.name)
        assertTrue(receiver.endpoint.unsaved.isEmpty())
        net.advance(5_000)
        net.routers[0].enqueue(receiver.endpoint.identity, "second".encodeToByteArray())
        net.run(0 to 1)
        assertTrue(receiver.endpoint.unsaved.isEmpty())
        assertEquals(1, net.routers[1].entries.count { it.box == Box.IN })
        val reopened = Vault(master, false, store)
        assertTrue(request.contact.id in reopened.endpoint.blocked)
        assertTrue(reopened.book.saved.isEmpty())
        assertThrows(Refused::class.java) { reopened.book.save(request.contact, null) }
        reopened.book.unblock(request.contact.id)
        assertTrue(reopened.book.people.isEmpty())
    }

    @Test fun blockingAContactPausesBothDirectionsAndKeepsTheRecord() {
        val vault = phone()
        val other = endpointOnly().self
        vault.book.save(other, "Kept")
        vault.book.block(other.id, null)
        assertFalse(vault.endpoint.pinned(other.id))
        assertFalse(vault.endpoint.answerable(other.id))
        vault.book.unblock(other.id)
        assertTrue(vault.endpoint.pinned(other.id))
        assertEquals("Kept", vault.book[other.id]!!.alias)
    }

    @Test fun nameChangesArriveOnlyInsideAuthenticatedMessages() {
        val receiver = phone("Receiver")
        val sender = phone("Before")
        sender.book.save(receiver.endpoint.self, null)
        val card = IdentityCard.parse(sender.card())
        receiver.book.save(card.contact, "Alias", card.name, card.revision)
        val net = Network(listOf(sender.endpoint, receiver.endpoint))
        sender.renameSelf("After")
        net.routers[0].enqueue(receiver.endpoint.identity, "hello".encodeToByteArray())
        net.run(0 to 1)
        val person = receiver.book[sender.endpoint.identity]!!
        assertEquals("After", person.advertised)
        assertEquals("Alias", person.display)
        assertEquals("hello", net.routers[1].entries.single { it.box == Box.IN }.history!!.bytes().decodeToString())
    }

    @Test fun spentRetryBudgetIsNotShownAsQueued() {
        val id = Id(ByteArray(32) { 2 })
        val header = Header(Profile.MESH_LAB, Kind.TEXT, Id(ByteArray(16) { 1 }), Id(ByteArray(32) { 1 }), id, 1000)
        val envelope = Envelope(header, Id(byteArrayOf(1)), Id(byteArrayOf()))
        val row = Entry(header.id, envelope.digest, Box.OUT, 100_000, 200_000, envelope,
            attempts = mapOf(id to Attempt(java.util.UUID(0, 1), 1, Limits.DIRECT_TRIES, 0)))
        assertEquals(SPENT, messageState(row, 2000))
        assertEquals(SPENT_NOTE, waitingNote(row, SPENT, setOf(id)))
    }
}
