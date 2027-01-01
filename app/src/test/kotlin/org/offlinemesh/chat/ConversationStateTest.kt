package org.offlinemesh.chat

import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import org.junit.Assert.*
import org.junit.Test
import org.offlinemesh.core.*
import java.util.UUID

class ConversationStateTest {
    @Test fun labelsFollowDurableReceiptAndActualTransferState() {
        val origin = Id(ByteArray(32) { 1 })
        val destination = Id(ByteArray(32) { 2 })
        val header = Header(Profile.MESH_LAB, Kind.TEXT, Id(ByteArray(16) { 3 }),
            origin, destination, 1000, lifetime = 10_000)
        val envelope = Envelope(header, Id("fixture-0001".encodeToByteArray()), Id(byteArrayOf()))
        val row = Entry(header.id, envelope.digest, Box.OUT, 11_000, 20_000,
            envelope, history = Id("fixture-0001".encodeToByteArray()))
        assertEquals("Queued", messageState(row, 2000))
        assertEquals("Sending", messageState(row, 2000, setOf(row.id)))
        val accepted = row.copy(attempts = mapOf(destination to Attempt(UUID(0, 1), 1, 1, 3000, true)))
        assertEquals("Forwarded", messageState(accepted, 2000))
        assertEquals("Delivered", messageState(accepted.copy(delivered = true), 2000))
        assertEquals("Expired", messageState(row.copy(box = Box.SEEN), 12_000))
        assertEquals(1, conversationItems(listOf(row, row), origin, 2000).size)
        assertEquals("Expired", conversationItems(
            conversationRows(listOf(row.tombstone()), listOf(row)), origin, 12_000,
        ).single().state)
        val offered = row.copy(attempts = mapOf(destination to Attempt(UUID(0, 1), 1, 1, 3000)))
        assertEquals(STOPPED_NOTE, waitingNote(row, "Queued", null))
        assertEquals("Waiting for recipient connection", waitingNote(offered, "Queued", emptySet()))
        assertEquals("No recipient acceptance yet · retry when eligible", waitingNote(offered, "Queued", setOf(destination)))
        assertEquals("Awaiting verified delivery receipt", waitingNote(accepted, "Forwarded", setOf(destination)))
        assertNull(waitingNote(accepted.copy(delivered = true), "Delivered", setOf(destination)))
        val sending = conversationItems(listOf(accepted), origin, 2000, setOf(row.id)).single()
        assertEquals("Sending", sending.state)
        val self = SecureEndpoint(KeysetHandle.generateNew(Suite.hpke, RegistryConfiguration.get()),
            KeysetHandle.generateNew(Suite.signing, RegistryConfiguration.get())).self
        assertEquals("Forwarded", stoppedView(MeshView(
            self, "", emptyMap(), emptyMap(), listOf(sending), 1, "", emptyList(),
        )).messages.single().state)
    }
}
