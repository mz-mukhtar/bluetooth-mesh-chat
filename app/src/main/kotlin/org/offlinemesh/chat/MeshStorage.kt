package org.offlinemesh.chat

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Protected library access is serialized with the service writer. */
internal object MeshStorage {
    const val DATABASE = "mesh-v1.db"
    val writer = Mutex()
    val last = MutableStateFlow<MeshView?>(null)
    /** Outlives screens, so leaving one does not cancel a write the user asked for. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private suspend fun <T> offline(context: Context, action: Workspace.() -> T): T =
        withContext(Dispatchers.IO) {
            writer.withLock {
                MeshDatabase(context.applicationContext, DATABASE).use { db ->
                    val workspace = Workspace(db, openVault(db), relay = false)
                    try {
                        workspace.action()
                    } finally {
                        last.value = workspace.view(null)
                        Notifier(context.applicationContext).reconcile(workspace.vault.inbox)
                    }
                }
            }
        }

    suspend fun load(context: Context) = offline(context) { }

    /** Runs on the mesh actor while it is running, otherwise directly against storage. */
    suspend fun <T> perform(context: Context, session: MeshSession?, action: Workspace.() -> T): T =
        if (session != null) session.perform(action) else offline(context, action)
}
