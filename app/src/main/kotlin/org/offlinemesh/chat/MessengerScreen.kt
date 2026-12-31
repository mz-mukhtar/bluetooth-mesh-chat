package org.offlinemesh.chat

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id
import java.text.DateFormat
import java.util.Date

private const val TEST_MESSAGE = "fixture-0001"

@Composable
internal fun MessengerScreen(
    lab: LabState,
    access: LabAccess,
    storageError: String?,
    start: (Boolean, Boolean) -> Unit,
    stop: () -> Unit,
    requestAccess: () -> Unit,
    openSettings: () -> Unit,
    diagnostics: @Composable () -> Unit,
) {
    val stored by MeshStorage.last.collectAsState()
    val active by lab.mesh?.view?.collectAsState() ?: remember { mutableStateOf(null) }
    val view = active ?: stored
    var tab by rememberSaveable { mutableStateOf("Chats") }
    var contactSlot by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    var darkMode by rememberSaveable { mutableStateOf(context.getSharedPreferences("ui", 0).getString("theme", "system")) }
    val dark = when (darkMode) {
        "dark" -> true
        "light" -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    BackHandler(contactSlot != 0 || tab == "Diagnostics") {
        if (contactSlot != 0) contactSlot = 0 else tab = "Settings"
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        Scaffold(
            topBar = {
                Surface(shadowElevation = 2.dp) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Text(if (contactSlot != 0) view?.names?.get(contactSlot) ?: "Contact $contactSlot"
                            else if (tab == "Diagnostics") "Diagnostics" else "Mesh Chat",
                            style = MaterialTheme.typography.headlineSmall)
                        Text(if (lab.active) "Mesh active · relay ${if (lab.mesh?.relay == true) "on" else "off"}"
                            else "Mesh stopped", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            bottomBar = {
                if (contactSlot == 0 && tab != "Diagnostics") {
                    NavigationBar {
                        for (name in listOf("Chats", "Contacts", "Settings")) {
                            NavigationBarItem(selected = tab == name, onClick = { tab = name },
                                icon = { Text(name.take(1)) }, label = { Text(name) })
                        }
                    }
                }
            },
        ) { inset ->
            Box(Modifier.fillMaxSize().padding(inset)) {
                when {
                    contactSlot != 0 -> ConversationScreen(view, lab.mesh, contactSlot) { contactSlot = 0 }
                    tab == "Chats" -> ChatsScreen(view, lab, access, storageError, requestAccess,
                        { start(true, false) }, { contactSlot = it }, { tab = "Contacts" })
                    tab == "Contacts" -> ContactsScreen(view, lab.mesh, { contactSlot = it })
                    tab == "Settings" -> SettingsScreen(view, lab, access, start, stop, requestAccess,
                        openSettings, darkMode ?: "system", { selected ->
                            darkMode = selected
                            context.getSharedPreferences("ui", 0).edit().putString("theme", selected).apply()
                        }, { tab = "Diagnostics" })
                    else -> diagnostics()
                }
            }
        }
    }
}

@Composable
private fun ChatsScreen(
    view: MeshView?, lab: LabState, access: LabAccess, error: String?,
    requestAccess: () -> Unit, start: () -> Unit, open: (Int) -> Unit, contacts: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (view != null && view.pins.isEmpty() && view.messages.isEmpty()) {
                Text("Offline Bluetooth messaging", style = MaterialTheme.typography.titleLarge)
                Text("Your identity stays on this device. Exchange and verify contact QR codes in person. " +
                    "Start mesh when you choose, and enable relaying only if you want to help carry encrypted messages.")
            }
            when {
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                view == null -> CircularProgressIndicator()
                !lab.active && access.blocker != null -> {
                    Text(access.blocker)
                    Button(requestAccess) { Text("Resolve access") }
                }
                !lab.active -> {
                    Text("Messages wait on this phone until you start Bluetooth mesh.")
                    Button(start) { Text("Start mesh") }
                }
            }
        }
        item {
            OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth(),
                label = { Text("Search chats") }, singleLine = true)
        }
        val conversations = view?.pins?.entries?.mapNotNull { (slot, contact) ->
            val latest = view.messages.firstOrNull { it.contact == contact.id }
            if (latest == null) null else Triple(slot, view.names[slot] ?: "Contact $slot", latest)
        }?.filter { it.second.contains(query, ignoreCase = true) }.orEmpty()
        if (conversations.isEmpty()) item {
            Text("No conversations yet")
            TextButton(contacts) { Text("Choose a verified contact") }
        }
        items(conversations, key = { it.first }) { (slot, name, latest) ->
            Card(Modifier.fillMaxWidth().clickable { open(slot) }) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ContactAvatar(name)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(latest.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (latest.outgoing) Text(latest.state, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(time(latest.created), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ContactAvatar(name: String) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
        }
    }
}

private fun time(epoch: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epoch))

@Composable
private fun ConversationScreen(view: MeshView?, mesh: MeshSession?, slot: Int, back: () -> Unit) {
    val contact = view?.pins?.get(slot)
    val messages = view?.messages?.filter { it.contact == contact?.id }?.sortedBy { it.created }.orEmpty()
    var draft by remember(slot) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        TextButton(back) { Text("Back to chats") }
        if (contact == null) {
            Text("This contact needs verification", Modifier.padding(20.dp))
            return@Column
        }
        Text("Verified fingerprint ${contact.id.fingerprint()}", Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (messages.isEmpty()) item { Text("Messages will appear here after a secure test exchange") }
            items(messages, key = { it.id.hashCode() }) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement =
                    if (message.outgoing) Arrangement.End else Arrangement.Start) {
                    Surface(shape = RoundedCornerShape(18.dp), color = if (message.outgoing)
                        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                        Column(Modifier.widthIn(max = 320.dp).padding(12.dp)) {
                            Text(message.text)
                            Text("${time(message.created)} · ${message.state}",
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (mesh == null) Text("Mesh stopped. Start it in Settings to send a test fixture.", Modifier.padding(16.dp))
        OutlinedTextField(draft, { draft = it.take(1024) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text("Message draft") }, supportingText = {
                Text("Personal messaging stays locked until security acceptance")
            }, maxLines = 4)
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ draft = TEST_MESSAGE }) { Text("Use test fixture") }
            Button(onClick = {
                mesh?.sendDraft(slot, contact.id, draft)
                draft = ""
            }, enabled = mesh != null && draft == TEST_MESSAGE) { Text("Send") }
        }
    }
}

@Composable
private fun ContactsScreen(view: MeshView?, mesh: MeshSession?, open: (Int) -> Unit) {
    var slot by remember { mutableIntStateOf(1) }
    var candidate by remember { mutableStateOf<Contact?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    var name by remember(slot) { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        if (!it) warning = "Camera access denied"
    }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            if (view == null) Text("Opening local identity…") else {
                Text("My identity", style = MaterialTheme.typography.titleLarge)
                val image = remember(view.self) {
                    Bitmap.createBitmap(qrPixels(view.self.qr, 512), 512, 512, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Image(image, "Public identity QR", Modifier.fillMaxWidth().heightIn(max = 280.dp))
                Text(view.self.id.fingerprint(), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item { Text("Verified contacts", style = MaterialTheme.typography.titleLarge) }
        for (number in 1..4) {
            val contact = view?.pins?.get(number)
            item(key = "contact$number") {
                Card(Modifier.fillMaxWidth().clickable { slot = number; if (contact != null) open(number) }) {
                    Column(Modifier.padding(16.dp)) {
                        Text(view?.names?.get(number) ?: if (contact == null) "Empty contact $number" else "Contact $number",
                            style = MaterialTheme.typography.titleMedium)
                        if (contact != null) Text("Verified · ${contact.id.fingerprint()}",
                            style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        TextButton({ slot = number }) { Text("Manage") }
                    }
                }
            }
        }
        item {
            Text("Manage contact $slot", style = MaterialTheme.typography.titleMedium)
            if (mesh == null) Text("Start mesh in Settings to manage contacts")
            else {
                view?.pins?.get(slot)?.let { current ->
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Local name") }, singleLine = true)
                    Button({ mesh.rename(slot, name) }, enabled = name.isNotBlank()) { Text("Save name") }
                    TextButton({ confirmRemove = true }) { Text("Remove contact") }
                    if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
                        title = { Text("Remove verified contact?") },
                        text = { Text("Queued messages to this identity will pause. Forwarded copies may remain elsewhere.") },
                        confirmButton = { TextButton({ mesh.remove(slot, current.id); confirmRemove = false }) { Text("Remove") } },
                        dismissButton = { TextButton({ confirmRemove = false }) { Text("Cancel") } })
                }
                Button({ camera.launch(Manifest.permission.CAMERA) }) {
                    Text(if (view?.pins?.get(slot) == null) "Scan contact QR" else "Re-verify replacement")
                }
            }
        }
        if (scanning) item {
            Scanner {
                scanning = false
                candidate = it
                if (it == null) warning = "Invalid QR or camera unavailable"
            }
        }
        candidate?.let { found -> item {
            Text("Compare the full fingerprint with the person before pinning")
            Text(found.id.fingerprint(), fontFamily = FontFamily.Monospace)
            Button({ mesh?.pin(slot, found, view?.pins?.get(slot)?.id); candidate = null }) {
                Text("Verify and save")
            }
            TextButton({ candidate = null }) { Text("Cancel") }
        } }
        if (warning.isNotEmpty()) item { Text(warning, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun SettingsScreen(
    view: MeshView?, lab: LabState, access: LabAccess, start: (Boolean, Boolean) -> Unit,
    stop: () -> Unit, requestAccess: () -> Unit, openSettings: () -> Unit,
    theme: String, setTheme: (String) -> Unit, diagnostics: () -> Unit,
) {
    var name by remember(view?.self?.id) { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("Bluetooth mesh", style = MaterialTheme.typography.titleLarge)
            Text(if (lab.active) "Running with ${lab.peers.size} usable Bluetooth links"
                else access.blocker ?: "Stopped")
            Text("Messages can travel directly or through participating phones when a path becomes available.")
            if (lab.active) {
                Text("Relaying ${if (lab.mesh?.relay == true) "enabled" else "disabled"}")
                Button(stop) { Text("Stop mesh") }
                Text("Stop and restart to change relaying")
            } else if (access.blocker == null) {
                Button({ start(true, false) }) { Text("Start mesh · Relay off") }
                OutlinedButton({ start(true, true) }) { Text("Start mesh · Relay on") }
            } else {
                Text(access.blocker)
                Button(requestAccess) { Text("Resolve access") }
                TextButton(openSettings) { Text("Android app settings") }
            }
        }
        item {
            Text("Profile", style = MaterialTheme.typography.titleLarge)
            Text("Display name ${view?.selfName ?: "Loading"}")
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Change display name") }, singleLine = true)
            Button({ lab.mesh?.renameSelf(name); name = "" }, enabled = lab.mesh != null && name.isNotBlank()) {
                Text("Save locally")
            }
            Text("Identity fingerprint ${view?.self?.id?.fingerprint() ?: "Unavailable"}",
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        item {
            Text("Appearance", style = MaterialTheme.typography.titleLarge)
            Row { for (option in listOf("system", "light", "dark")) {
                FilterChip(selected = theme == option, onClick = { setTheme(option) },
                    label = { Text(option.replaceFirstChar(Char::uppercase)) }, modifier = Modifier.padding(end = 8.dp))
            } }
        }
        item {
            Text("Privacy and storage", style = MaterialTheme.typography.titleLarge)
            Text("Notifications show mesh activity without message text or contact names. Local history is encrypted on this device.")
            TextButton({ confirmClear = true }, enabled = lab.mesh != null) { Text("Clear local message history") }
            if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
                title = { Text("Clear local history?") },
                text = { Text("This clears conversations on this phone. Pending encrypted delivery and copies on other phones remain.") },
                confirmButton = { TextButton({ lab.mesh?.clearHistory(); confirmClear = false }) { Text("Clear") } },
                dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } })
            TextButton(diagnostics) { Text("Open diagnostics and insecure direct lab") }
        }
        item {
            Text("Development build 0.4-5-prototype")
            Text("Security and physical acceptance are pending. Routing metadata is visible. Static recipient keys have no forward secrecy.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
