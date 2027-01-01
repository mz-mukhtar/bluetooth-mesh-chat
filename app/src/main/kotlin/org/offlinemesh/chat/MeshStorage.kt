package org.offlinemesh.chat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.offlinemesh.core.Id

/** Protected library reads are serialized with the service writer. */
internal object MeshStorage {
    val writer = Mutex()
    val last = MutableStateFlow<MeshView?>(null)

    private fun snapshot(vault: Vault, journal: SqlJournal): MeshView {
        val rows = journal.load().second
        val history = conversationRows(rows, journal.history(120))
        return MeshView(vault.endpoint.self, vault.localName, vault.endpoint.contacts, vault.names.toMap(),
            conversationItems(history, vault.endpoint.identity, System.currentTimeMillis()),
            0, "Mesh stopped", emptyList(), vault.endpoint.unsaved,
            pending = rows.count { it.box == org.offlinemesh.core.Box.OUT && it.pending &&
                it.envelope?.header?.kind == org.offlinemesh.core.Kind.TEXT })
    }

    private suspend fun <T> edit(context: Context, action: (MeshDatabase, Vault, SqlJournal) -> T): T =
        withContext(Dispatchers.IO) {
        writer.withLock {
            MeshDatabase(context.applicationContext, "mesh-v1.db").use { db ->
                val vault = openVault(db)
                val journal = SqlJournal(db, vault.protection)
                val result = action(db, vault, journal)
                last.value = snapshot(vault, journal)
                result
            }
        }
    }

    suspend fun load(context: Context) = edit(context) { _, _, _ -> }

    suspend fun pin(context: Context, slot: Int, contact: Contact, previous: Id?) =
        edit(context) { db, vault, _ -> db.transaction { vault.pin(slot, contact, previous) } }

    suspend fun rename(context: Context, slot: Int, name: String) =
        edit(context) { _, vault, _ -> vault.rename(slot, name.trim()) }

    suspend fun renameSelf(context: Context, name: String) =
        edit(context) { _, vault, _ -> vault.renameSelf(name.trim()) }

    suspend fun remove(context: Context, slot: Int, expected: Id) =
        edit(context) { db, vault, _ -> db.transaction { vault.remove(slot, expected) } }

    suspend fun ignore(context: Context, sender: Id) =
        edit(context) { _, vault, journal ->
            val (watermark, rows) = journal.load()
            val changed = rows.filter { it.history != null && it.envelope?.header?.origin == sender && it.box != org.offlinemesh.core.Box.OUT }
                .map { it.copy(history = null) }
            val archived = journal.history(256).filter { it.envelope?.header?.origin == sender && it.box != org.offlinemesh.core.Box.OUT }
                .map { it.id }
            journal.clearHistoryFor(watermark, changed, archived)
            vault.ignore(sender)
        }

    suspend fun clearHistory(context: Context) = edit(context) { _, _, journal ->
        val (watermark, rows) = journal.load()
        journal.clearHistory(watermark, rows.filter { it.history != null }.map { it.copy(history = null) })
    }
}
