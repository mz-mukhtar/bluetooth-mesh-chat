package org.offlinemesh.chat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.offlinemesh.core.Entry

/** Protected library reads are serialized with the service writer. */
internal object MeshStorage {
    val writer = Mutex()
    val last = MutableStateFlow<MeshView?>(null)

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        writer.withLock {
            MeshDatabase(context.applicationContext, "mesh-v1.db").use { db ->
                val vault = openVault(db)
                val journal = SqlJournal(db, vault.protection)
                val current = journal.load().second.associateBy(Entry::id)
                val archive = journal.history(120).map { current[it.id]?.copy(history = it.history) ?: it }
                val missing = current.values.filter { it.history != null && archive.none { saved -> saved.id == it.id } }
                last.value = MeshView(vault.endpoint.self, vault.localName, vault.endpoint.contacts, vault.names.toMap(),
                    conversationItems(archive + missing, vault.endpoint.identity, System.currentTimeMillis()),
                    "Mesh stopped", emptyList())
            }
        }
    }
}
