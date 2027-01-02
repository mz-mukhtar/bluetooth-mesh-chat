package org.offlinemesh.chat

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsScreen(
    ui: Ui, controls: MeshControls, theme: String, setTheme: (String) -> Unit,
    relayPreference: Boolean, setRelayPreference: (Boolean) -> Unit,
) {
    val view = ui.view
    val lab = ui.lab
    val access = controls.access
    var confirmClear by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val preferences = remember(context) { UiPreferences(context) }
    var previews by remember { mutableStateOf(preferences.previews) }
    var topology by remember { mutableStateOf(preferences.topology) }
    var carry by remember { mutableStateOf(preferences.carry) }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(view?.selfName?.ifBlank { "Me" } ?: "Me", 0, 56)
                    Column(Modifier.weight(1f)) {
                        Text(view?.selfName?.ifBlank { "Your profile" } ?: "Opening identity…",
                            style = MaterialTheme.typography.titleLarge)
                        Text("Local identity · private keys stay on this phone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ ui.nav.push("MyCard") }) { Text("Edit") }
                }
            }
        }
        item { SettingsSection("PROFILE & IDENTITY") }
        item { SettingsAction("My identity card", "Your QR code and display name", "Contacts") { ui.nav.push("MyCard") } }
        item { SettingsAction("Fingerprint", view?.self?.id?.fingerprint()?.take(19)?.plus("…") ?: "Unavailable",
            "Contacts") { ui.nav.push("MyCard") } }
        item { SettingsSection("NETWORK & PARTICIPATION") }
        item {
            val status = when {
                lab.mesh != null -> "Running · ${view?.neighbors ?: 0} linked nearby"
                lab.active -> "Insecure diagnostic lab active"
                else -> access.blocker ?: "Stopped"
            }
            SettingsAction("Bluetooth mesh", status, "Mesh") { ui.nav.tab("Mesh") }
        }
        item {
            Row(Modifier.fillMaxWidth().toggleable(relayPreference, role = Role.Switch, onValueChange = setRelayPreference)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Relay for others", style = MaterialTheme.typography.bodyLarge)
                    Text(if (lab.mesh != null) "Current session: ${if (lab.mesh.relay) "on" else "off"} · changes apply after restart"
                        else "Optional · applies when you next start the mesh",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(relayPreference, null)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().toggleable(topology, role = Role.Switch) { topology = it; preferences.topology = it }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share network reports", style = MaterialTheme.typography.bodyLarge)
                    Text("Tells nearby sharing phones, under a temporary alias, how many links you have, which " +
                        "sharing phones you are linked to and whether you relay. Relaying phones pass it one step " +
                        "further. A phone linked to you can tell it is yours. No names, contacts or messages.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(topology, null)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().toggleable(carry, role = Role.Switch) { carry = it; preferences.carry = it }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Carry public channels", style = MaterialTheme.typography.bodyLarge)
                    Text("While relaying, also pass on public posts from channels you have not joined.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(carry, null)
            }
        }
        item {
            when {
                lab.mesh != null || lab.active -> OutlinedButton(controls.stop, Modifier.fillMaxWidth()) { Text("Stop mesh") }
                access.blocker == null -> Button({ controls.start(true, relayPreference) }, Modifier.fillMaxWidth()) { Text("Start mesh") }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(controls.requestAccess) { Text("Resolve access") }
                    TextButton(controls.openSettings) { Text("Android settings") }
                }
            }
        }
        item { SettingsSection("PRIVACY & SECURITY") }
        item { SettingsAction("Verified contacts and requests", "Review, block and unblock identities", "Contacts") { ui.nav.tab("Contacts") } }
        item {
            val setPreviews = { on: Boolean ->
                previews = on
                preferences.previews = on
                if (!on) Notifier(context.applicationContext).cancelMessages()
            }
            Row(Modifier.fillMaxWidth().toggleable(previews, role = Role.Switch, onValueChange = setPreviews)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show message previews", style = MaterialTheme.typography.bodyLarge)
                    Text(if (previews) "Notifications include names and text · hidden on the lock screen if Android is set to hide private content"
                        else "Notifications say only that a message arrived",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(previews, null)
            }
        }
        item { SettingsAction("Notification sound and vibration", "Android settings for each message type", "Settings") {
            Notifier(context.applicationContext).createChannels()
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        } }
        item { SettingsAction("Clear local history", "Keeps keys, contacts, pending delivery and replay records", "Settings",
            { confirmClear = true }) }
        item { SettingsSection("APPEARANCE") }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in listOf("system", "light", "dark")) FilterChip(
                selected = theme == option, onClick = { setTheme(option) },
                label = { Text(option.replaceFirstChar(Char::uppercase)) })
        } }
        item { SettingsSection("INFORMATION") }
        item { SettingsAction("Diagnostics", "Local transport and test controls", "Mesh") { ui.nav.push("Diagnostics") } }
        item { SettingsAction("About Mesh Chat", "Version, creator, links and notices", "Settings") { ui.nav.push("About") } }
        item { Text("Experimental Alpha · security and physical acceptance pending",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("Clear local history?") },
        text = { Text("Conversations disappear from this phone. Your identity, contacts, pending deliveries and replay protection stay. Copies on other phones remain.") },
        confirmButton = { TextButton({
            ui.actions.run({ clearHistory() })
            confirmClear = false
        }) { Text("Clear history") } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } })
}

@Composable private fun SettingsSection(title: String) {
    Text(title, Modifier.padding(top = 18.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
}

@Composable private fun SettingsAction(title: String, detail: String, icon: String, action: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (action != null) Modifier.clickable(onClick = action) else Modifier)
        .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { TabIcon(icon) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) Text("›", style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val PROJECT_URL = "https://github.com/mz-mukhtar/bluetooth-mesh-chat"
private const val PROFILE_URL = "https://github.com/mz-mukhtar"

private fun openExternal(context: android.content.Context, url: String) =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess

@Composable internal fun AboutScreen(ui: Ui) {
    val context = LocalContext.current
    val version = remember(context) { runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} · build ${it.longVersionCode}" }
    }.getOrDefault("Version unavailable") }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Image(painterResource(R.drawable.ic_mesh_mark), "Mesh Chat logo", Modifier.size(80.dp))
            Column { Text("Mesh Chat", style = MaterialTheme.typography.headlineMedium)
                Text(version, style = MaterialTheme.typography.bodyMedium)
                Text("EXPERIMENTAL ALPHA", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium) }
        } }
        item { Text("Offline Bluetooth messaging between participating phones. A nearby recipient is preferred; opted-in devices can store and forward encrypted envelopes when a route becomes available.") }
        item { SettingsSection("CREATOR & DEVELOPER") }
        item { Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar("Mukhtar", 0, 54)
            Column { Text("Mukhtar", style = MaterialTheme.typography.titleMedium)
                Text("@mz-mukhtar", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } }
        item { SettingsAction("GitHub profile", PROFILE_URL, "Contacts", { openExternal(context, PROFILE_URL) }) }
        item { SettingsSection("PROJECT LINKS") }
        item { SettingsAction("Source repository", PROJECT_URL, "Mesh", { openExternal(context, PROJECT_URL) }) }
        item { SettingsAction("Download releases", "$PROJECT_URL/releases", "Mesh", { openExternal(context, "$PROJECT_URL/releases") }) }
        item { SettingsAction("Report bugs or feedback", "$PROJECT_URL/issues", "Chats", { openExternal(context, "$PROJECT_URL/issues") }) }
        item { SettingsAction("Share application", "Share the project link with a friend", "Settings", {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, PROJECT_URL)
            context.startActivity(Intent.createChooser(share, "Share Mesh Chat"))
        }) }
        item { SettingsSection("SECURITY & LIMITATIONS") }
        item { Text("Messages are encrypted end to end. Nearby peers can observe routing metadata. Static recipient keys provide no forward secrecy. Background reliability depends on Android and device policy. Delivery is not guaranteed; physical and security acceptance remain pending.",
            style = MaterialTheme.typography.bodyMedium) }
        item { SettingsAction("Dependency notices", "Libraries and licenses used by this build", "Settings") { ui.nav.push("Notices") } }
        item { Text("Built in Ethiopia", Modifier.fillMaxWidth().padding(top = 20.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable internal fun NoticesScreen() {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Project license has not yet been selected. Source visibility does not grant an open-source license.") }
        item { SettingsSection("RUNTIME DEPENDENCIES") }
        item { Text("Google Tink · Apache License 2.0\nZXing Core · Apache License 2.0\nAndroidX Activity, Camera and Compose · Apache License 2.0\nKotlin and kotlinx.coroutines · Apache License 2.0") }
        item { SettingsSection("BUILD & TEST TOOLS") }
        item { Text("JUnit 4 · Eclipse Public License 1.0\nRobolectric · MIT License\nAndroid Gradle Plugin and Gradle · see their respective notices") }
        item { Text("See the source repository for exact dependency versions and upstream license texts.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
