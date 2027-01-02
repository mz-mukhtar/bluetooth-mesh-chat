package org.offlinemesh.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id

@Composable
internal fun MeshScreen(ui: Ui, controls: MeshControls) {
    val view = ui.view
    val lab = ui.lab
    val access = controls.access
    val links = if (lab.mesh != null) view?.links.orEmpty() else emptyList()
    var selected by remember { mutableStateOf<Id?>(null) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            MeshMap(links.map { link ->
                // HELLO is a routing claim, not proof that this link belongs to a pinned contact.
                MapNode("Nearby device", link.relay, false)
            }, lab.mesh != null)
        }
        item {
            Text(when {
                lab.mesh == null -> "Mesh is off"
                links.isEmpty() -> "Looking for nearby devices…"
                links.size == 1 -> "1 device linked"
                else -> "${links.size} devices linked"
            }, style = MaterialTheme.typography.titleLarge)
            Text("Nearby link identity is unverified · Violet ring: relaying",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${view?.pending ?: 0} outgoing messages pending · only local links are shown",
                style = MaterialTheme.typography.bodyMedium)
            if (lab.active) Text("${lab.discoveryObservations} discovery observations" +
                (lab.latestScanRssi?.let { " · latest signal $it dBm" } ?: "") +
                " · not a distance or unique-device count",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(links, key = { stableItemKey(it.node) }) { link ->
            Card(Modifier.fillMaxWidth().clickable { selected = if (selected == link.node) null else link.node }) {
                Column(Modifier.padding(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val name = "Nearby device"
                    Avatar(name, seed(link.node))
                    Column {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text("Usable link · relay claim ${if (link.relay) "on" else "off"}",
                            style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                    }
                }
                if (selected == link.node) Text("This device is connected locally. Contact identity and signal strength are not verified from this link. No remote route is inferred.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            when {
                lab.mesh != null -> Button(controls.stop) { Text("Stop mesh") }
                lab.active -> Text("Insecure direct lab is active. Stop it in Diagnostics first.")
                access.blocker != null -> {
                    Text(access.blocker)
                    Button(controls.requestAccess) { Text("Resolve access") }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ controls.start(true, false) }) { Text("Start mesh") }
                    OutlinedButton({ controls.start(true, true) }) { Text("Start with relay") }
                }
            }
        }
    }
}

