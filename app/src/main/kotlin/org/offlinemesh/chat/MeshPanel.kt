package org.offlinemesh.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Diagnostic controls for the secure session. Contacts are managed on the Contacts tab. */
@Composable
internal fun MeshPanel(mesh: MeshSession) {
    val view by mesh.view.collectAsState()
    val data = view ?: return Text("Opening protected identity…")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Encrypted mesh · Relay ${if (mesh.relay) "on" else "off"}", style = MaterialTheme.typography.titleLarge)
        Text("Stop and restart to change relay mode. Routing IDs are visible to peers.")
        Text(data.summary)
        data.recent.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        for (person in data.contacts.filter { !it.blocked }.take(16)) {
            OutlinedButton({
                MeshStorage.scope.launch {
                    runCatching { mesh.perform { send(person.id, DevelopmentMessagePolicy.fixture) } }
                        .onFailure { LabConsole.note("Fixture not queued") }
                }
            }) { Text("Send encrypted fixture to ${person.display}") }
        }
    }
}
