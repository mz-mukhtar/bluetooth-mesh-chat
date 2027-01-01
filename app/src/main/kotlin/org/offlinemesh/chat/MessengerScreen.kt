package org.offlinemesh.chat

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.offlinemesh.core.Id
import java.text.DateFormat
import java.util.Base64
import java.util.Date

/** Full immutable ID as a Compose key; hashCode can collide for attacker-chosen IDs. */
internal fun stableItemKey(id: Id): String = Base64.getUrlEncoder().withoutPadding().encodeToString(id.bytes())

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
    var stranger by remember { mutableStateOf<Id?>(null) }
    val context = LocalContext.current
    val uiSettings = remember(context) { UiPreferences(context) }
    var darkMode by rememberSaveable { mutableStateOf(uiSettings.theme) }
    var relayPreference by rememberSaveable { mutableStateOf(uiSettings.relay) }
    val dark = when (darkMode) {
        "dark" -> true
        "light" -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    // Status and navigation icons follow the theme chosen in the app, not only the system one.
    DisposableEffect(dark) {
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        (context as? ComponentActivity)?.enableEdgeToEdge(style, style)
        onDispose { }
    }
    val open = contactSlot != 0 || stranger != null
    fun close() {
        contactSlot = 0
        stranger = null
        tab = "Chats"
    }
    BackHandler(open || tab in listOf("Diagnostics", "About", "Notices")) {
        if (open) close() else tab = "Settings"
    }
    MeshTheme(dark) {
        Scaffold(
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(painterResource(R.drawable.ic_mesh_mark), "Mesh Chat logo", Modifier.size(34.dp))
                        Text(when {
                            contactSlot != 0 -> view?.names?.get(contactSlot) ?: "Contact $contactSlot"
                            stranger != null -> "Not in your contacts"
                            tab == "Diagnostics" -> "Diagnostics"
                            tab == "About" -> "About Mesh Chat"
                            tab == "Notices" -> "Dependency notices"
                            else -> "Mesh Chat"
                        }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Dot(if (lab.mesh != null) MaterialTheme.colorScheme.primary
                                else if (lab.active) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.outline)
                            Text(when {
                                lab.mesh != null -> "Mesh active · relay ${if (lab.mesh.relay) "on" else "off"}"
                                lab.active -> "Insecure direct lab active"
                                else -> "Mesh stopped"
                            }, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            bottomBar = {
                if (!open && tab != "Diagnostics") {
                    NavigationBar {
                        for (name in listOf("Chats", "Contacts", "Mesh", "Settings")) {
                            NavigationBarItem(selected = tab == name, onClick = { tab = name },
                                icon = { TabIcon(name) }, label = { Text(name) })
                        }
                    }
                }
            },
        ) { inset ->
            Box(Modifier.fillMaxSize().padding(inset), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                    when {
                        contactSlot != 0 -> ConversationScreen(view, lab.mesh, contactSlot, ::close)
                        stranger != null -> UnsavedScreen(view, lab.mesh, stranger!!, ::close,
                            { slot -> stranger = null; contactSlot = slot })
                        tab == "Chats" -> ChatsScreen(view, lab, access, storageError, requestAccess,
                            { start(true, relayPreference) }, { contactSlot = it }, { stranger = it },
                            { tab = "Contacts" }, { tab = "Mesh" })
                        tab == "Mesh" -> MeshScreen(view, lab, access, start, stop, requestAccess)
                        tab == "Contacts" -> ContactsScreen(view, lab.mesh, { contactSlot = it })
                        tab == "Settings" -> SettingsScreen(view, lab, access, start, stop, requestAccess,
                            openSettings, darkMode ?: "system", { selected ->
                                darkMode = selected
                                uiSettings.theme = selected
                            }, relayPreference, { enabled ->
                                relayPreference = enabled
                                uiSettings.relay = enabled
                            }, { tab = "Diagnostics" }, { tab = "About" },
                            { tab = "Contacts" }, { tab = "Mesh" })
                        tab == "About" -> AboutScreen({ tab = "Settings" }, { tab = "Notices" })
                        tab == "Notices" -> NoticesScreen { tab = "About" }
                        else -> diagnostics()
                    }
                }
            }
        }
    }
}

@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color) =
    Box(Modifier.size(8.dp).background(color, CircleShape))

private fun seed(id: Id) = id.bytes().fold(0) { total, byte -> total * 31 + byte }

@Composable
private fun MeshScreen(
    view: MeshView?, lab: LabState, access: LabAccess, start: (Boolean, Boolean) -> Unit,
    stop: () -> Unit, requestAccess: () -> Unit,
) {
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
                lab.mesh != null -> Button(stop) { Text("Stop mesh") }
                lab.active -> Text("Insecure direct lab is active. Stop it in Diagnostics first.")
                access.blocker != null -> {
                    Text(access.blocker)
                    Button(requestAccess) { Text("Resolve access") }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ start(true, false) }) { Text("Start mesh") }
                    OutlinedButton({ start(true, true) }) { Text("Start with relay") }
                }
            }
        }
    }
}

@Composable
private fun ChatsScreen(
    view: MeshView?, lab: LabState, access: LabAccess, error: String?,
    requestAccess: () -> Unit, start: () -> Unit, open: (Int) -> Unit, openStranger: (Id) -> Unit,
    contacts: () -> Unit, mesh: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (view != null && view.pins.isEmpty() && view.messages.isEmpty()) {
                Text("Offline Bluetooth messaging", style = MaterialTheme.typography.titleLarge)
                Text("Add someone by scanning their QR code, then start the mesh. No internet or SIM is used.")
            }
            when {
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                view == null -> CircularProgressIndicator()
                lab.active && lab.mesh == null -> Text("Insecure direct lab is active. Stop it in Diagnostics before starting secure mesh.")
                !lab.active && access.blocker != null -> {
                    Text(access.blocker)
                    Button(requestAccess) { Text("Resolve access") }
                }
                !lab.active -> {
                    Text("Messages wait on this phone until you start Bluetooth mesh.")
                    Button(start) { Text("Start mesh") }
                }
                else -> Surface(color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().clickable(onClick = mesh)) {
                    Text("${view.neighbors} linked nearby · open mesh map", Modifier.padding(14.dp),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        item {
            OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth(),
                label = { Text("Search chats") }, singleLine = true)
            TextButton(contacts) { Text("New conversation · choose verified contact") }
        }
        items(view?.unsaved.orEmpty(), key = { stableItemKey(it.contact.id) }) { sender ->
            val latest = view?.messages?.firstOrNull { it.contact == sender.contact.id }
            ChatRow("Not in your contacts", seed(sender.contact.id), latest?.text ?: "New sender",
                "${sender.count} of ${SecureEndpoint.MESSAGES} messages · tap to review",
                latest?.created) { openStranger(sender.contact.id) }
        }
        val conversations = view?.pins?.entries?.mapNotNull { (slot, contact) ->
            val latest = view.messages.firstOrNull { it.contact == contact.id } ?: return@mapNotNull null
            Triple(slot, view.names[slot] ?: "Contact $slot", latest)
        }?.filter { it.second.contains(query, ignoreCase = true) }.orEmpty()
        if (conversations.isEmpty() && view?.unsaved.isNullOrEmpty()) item {
            Text("No conversations yet")
            TextButton(contacts) { Text("Choose a verified contact") }
        }
        items(conversations, key = { it.first }) { (slot, name, latest) ->
            ChatRow(name, seed(latest.contact), latest.text, if (latest.outgoing) latest.state else null,
                latest.created) { open(slot) }
        }
    }
}

@Composable
private fun ChatRow(name: String, seed: Int, preview: String, status: String?, created: Long?, open: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = open)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(name, seed)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (status != null) Text(status, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (created != null) Text(time(created), style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun time(epoch: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epoch))

@Composable
private fun MessageList(messages: List<ConversationItem>, empty: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    // Keyed items keep the old position when a message arrives, so follow the newest one explicitly.
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
    }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(16.dp), reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)) {
        if (messages.isEmpty()) item { Text(empty) }
        items(messages.asReversed(), key = { stableItemKey(it.id) }) { message ->
            Column(Modifier.fillMaxWidth(), horizontalAlignment =
                if (message.outgoing) Alignment.End else Alignment.Start) {
                Surface(shape = RoundedCornerShape(18.dp, 18.dp,
                    if (message.outgoing) 4.dp else 18.dp, if (message.outgoing) 18.dp else 4.dp),
                    color = if (message.outgoing) colors.primaryContainer else colors.surfaceVariant) {
                    Column(Modifier.widthIn(max = 320.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(message.text, style = MaterialTheme.typography.bodyLarge)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Dot(when (message.state) {
                                "Delivered", "Received" -> colors.primary
                                "Failed", "Expired" -> colors.error
                                "Forwarded", "Sending" -> colors.secondary
                                else -> colors.tertiary
                            })
                            Text("${time(message.created)} · ${message.state}",
                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                message.note?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ConversationScreen(view: MeshView?, mesh: MeshSession?, slot: Int, back: () -> Unit) {
    val contact = view?.pins?.get(slot)
    val messages = view?.messages?.filter { it.contact == contact?.id }?.sortedBy { it.created }.orEmpty()
    var draft by remember(slot) { mutableStateOf("") }
    var sending by remember(slot, mesh) { mutableStateOf(false) }
    var error by remember(slot) { mutableStateOf<String?>(null) }
    val checked = remember(draft) { DevelopmentMessagePolicy.validate(draft) }
    Column(Modifier.imePadding().fillMaxSize()) {
        TextButton(back) { Text("Back to chats") }
        if (contact == null) {
            Text("This contact needs verification", Modifier.padding(20.dp))
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(view?.names?.get(slot) ?: "Contact", seed(contact.id))
            Column {
                Text(view?.names?.get(slot) ?: "Contact $slot", style = MaterialTheme.typography.titleLarge)
                Text("Verified contact", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        MessageList(messages, "No messages yet", Modifier.weight(1f))
        if (mesh == null) Text("Mesh is stopped · start it to send", Modifier.padding(horizontal = 16.dp))
        if (error != null) Text(checkNotNull(error), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(draft, { draft = it; error = null }, Modifier.weight(1f),
                enabled = !sending, label = { Text("Message") },
                placeholder = { Text("Write a secure message") },
                supportingText = {
                    when {
                        checked.error != null && draft.isNotEmpty() -> Text(checked.error)
                        checked.size >= 800 -> Text("${checked.size} / ${org.offlinemesh.core.Limits.TEXT} UTF-8 bytes")
                    }
                }, isError = checked.error != null && draft.isNotEmpty(), minLines = 1, maxLines = 5)
            Button(onClick = {
                val content = draft
                sending = true
                mesh?.sendDraft(slot, contact.id, content) { failure ->
                    sending = false
                    if (failure == null) draft = "" else error = failure
                }
            }, enabled = mesh != null && checked.valid && !sending,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(if (sending) "Saving" else "Send") }
        }
    }
}

@Composable
private fun UnsavedScreen(view: MeshView?, mesh: MeshSession?, id: Id, back: () -> Unit, saved: (Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sender = view?.unsaved?.firstOrNull { it.contact.id == id }
    var confirm by remember { mutableStateOf(false) }
    var ignore by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    val free = (1..4).firstOrNull { view?.pins?.get(it) == null }
    Column(Modifier.fillMaxSize()) {
        TextButton(back) { Text("Back to chats") }
        if (sender == null) {
            Text("This sender is no longer waiting", Modifier.padding(20.dp))
            return@Column
        }
        val full = sender.count >= SecureEndpoint.MESSAGES
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (full) "Limit reached: save this contact to receive more"
                    else "${sender.count} of ${SecureEndpoint.MESSAGES} messages before you must save them",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                Text("Their name is unproven. Anyone with your QR code can write to you.",
                    style = MaterialTheme.typography.bodySmall)
                Text(sender.contact.id.fingerprint(), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ confirm = true }, enabled = free != null) { Text("Save contact") }
                    TextButton({ ignore = true }) { Text("Ignore") }
                }
                if (free == null) Text("All four contact slots are full. Remove one first.",
                    color = MaterialTheme.colorScheme.error)
                if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
            }
        }
        MessageList(view.messages.filter { it.contact == id }.sortedBy { it.created },
            "No messages kept", Modifier.weight(1f))
        Text("Save this contact to reply.", Modifier.padding(16.dp))
    }
    if (confirm && sender != null && free != null) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Save this contact?") },
        text = { Text("Ask them to open Contacts and compare this fingerprint with you:\n\n" +
            sender.contact.id.fingerprint()) },
        confirmButton = { TextButton({
            confirm = false
            fun done(ok: Boolean) {
                if (ok) saved(free) else warning = "Could not save this contact"
            }
            if (mesh != null) mesh.pin(free, sender.contact, null, ::done)
            else scope.launch { done(runCatching { MeshStorage.pin(context, free, sender.contact, null) }.isSuccess) }
        }) { Text("It matches · Save") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    if (ignore && sender != null) AlertDialog(onDismissRequest = { ignore = false },
        title = { Text("Ignore this sender?") },
        text = { Text("Their messages are hidden. This does not block them from writing again.") },
        confirmButton = { TextButton({
            ignore = false
            if (mesh != null) mesh.ignore(id)
            else scope.launch { runCatching { MeshStorage.ignore(context, id) } }
            back()
        }) { Text("Ignore") } },
        dismissButton = { TextButton({ ignore = false }) { Text("Cancel") } })
}

@Composable
private fun ContactsScreen(view: MeshView?, mesh: MeshSession?, open: (Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var slot by remember { mutableIntStateOf(1) }
    var candidate by remember { mutableStateOf<Contact?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var name by remember(slot) { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    var showOwnQr by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        if (!it) warning = "Camera access denied"
    }
    // The scanner and the save question are on top of everything, so neither can be scrolled past.
    if (scanning) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Point the rear camera at their QR code", style = MaterialTheme.typography.titleMedium)
            Scanner {
                scanning = false
                candidate = it
                if (it == null) warning = "Invalid QR or camera unavailable"
            }
            TextButton({ scanning = false }) { Text("Cancel") }
        }
        return
    }
    candidate?.let { found ->
        AlertDialog(onDismissRequest = { candidate = null },
            title = { Text("Save contact $slot?") },
            text = { Text("Compare the full fingerprint with the person before saving.\n\n" + found.id.fingerprint()) },
            confirmButton = { TextButton({
                saving = true
                val previous = view?.pins?.get(slot)?.id
                val saved = slot
                fun done(ok: Boolean) {
                    saving = false
                    if (ok) { candidate = null; warning = ""; notice = "Contact $saved saved" }
                    else { notice = ""; warning = "Verification rejected. Check this contact and try again." }
                }
                if (mesh != null) mesh.pin(slot, found, previous, ::done)
                else scope.launch { done(runCatching { MeshStorage.pin(context, saved, found, previous) }.isSuccess) }
            }, enabled = !saving && view != null) { Text("Verify and save") } },
            dismissButton = { TextButton({ candidate = null }) { Text("Cancel") } })
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium)
            if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
            if (view == null) Text("Opening local identity…") else {
                Text("My identity", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(view.selfName.ifBlank { "Me" }, 0)
                    Text(view.selfName.ifBlank { "Local identity" })
                }
                TextButton({ showOwnQr = !showOwnQr }) {
                    Text(if (showOwnQr) "Hide my public QR" else "Show my public QR")
                }
                if (showOwnQr) {
                val image = remember(view.self) {
                    Bitmap.createBitmap(qrPixels(view.self.qr, 512), 512, 512, Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Surface(color = androidx.compose.ui.graphics.Color.White, shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()) {
                    Image(image, "Public identity QR", Modifier.fillMaxWidth().heightIn(max = 280.dp).padding(8.dp))
                }
                Text(view.self.id.fingerprint(), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
                }
                Button({ warning = ""; camera.launch(Manifest.permission.CAMERA) }) {
                    Text("Scan contact QR")
                }
            }
        }
        item { Text("Verified contacts", style = MaterialTheme.typography.titleLarge) }
        for (number in 1..4) {
            val contact = view?.pins?.get(number)
            item(key = "contact$number") {
                Card(Modifier.fillMaxWidth().clickable { slot = number; if (contact != null) open(number) }) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val label = view?.names?.get(number)
                            ?: if (contact == null) "Empty contact $number" else "Contact $number"
                        Avatar(if (contact == null) "+" else label, contact?.let { seed(it.id) } ?: number)
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            if (contact != null) Text("Verified · ${contact.id.fingerprint()}",
                                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            TextButton({ slot = number }) { Text(if (slot == number) "Selected" else "Manage") }
                        }
                    }
                }
            }
        }
        item {
            Text("Manage contact $slot", style = MaterialTheme.typography.titleMedium)
            view?.pins?.get(slot)?.let { current ->
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Local name") }, singleLine = true)
                Button({
                    if (mesh != null) mesh.rename(slot, name)
                    else scope.launch {
                        runCatching { MeshStorage.rename(context, slot, name) }
                            .onFailure { warning = "Could not save contact name" }
                    }
                }, enabled = name.isNotBlank()) { Text("Save name") }
                TextButton({ confirmRemove = true }) { Text("Remove contact") }
                if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
                    title = { Text("Remove verified contact?") },
                    text = { Text("Queued messages to this identity will pause. " +
                        "If they write again they appear as not in your contacts.") },
                    confirmButton = { TextButton({
                        if (mesh != null) mesh.remove(slot, current.id)
                        else scope.launch {
                            runCatching { MeshStorage.remove(context, slot, current.id) }
                                .onFailure { warning = "Could not remove contact" }
                        }
                        confirmRemove = false
                    }) { Text("Remove") } },
                    dismissButton = { TextButton({ confirmRemove = false }) { Text("Cancel") } })
            }
            Button({ notice = ""; warning = ""; camera.launch(Manifest.permission.CAMERA) }) {
                Text(if (view?.pins?.get(slot) == null) "Scan contact QR" else "Re-verify replacement")
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    view: MeshView?, lab: LabState, access: LabAccess, start: (Boolean, Boolean) -> Unit,
    stop: () -> Unit, requestAccess: () -> Unit, openSettings: () -> Unit,
    theme: String, setTheme: (String) -> Unit,
    relayPreference: Boolean, setRelayPreference: (Boolean) -> Unit,
    diagnostics: () -> Unit, about: () -> Unit,
    contacts: () -> Unit, meshPage: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(view?.self?.id) { mutableStateOf("") }
    var editingName by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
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
                    TextButton({ editingName = !editingName }) { Text("Edit") }
                }
            }
        }
        if (editingName) item {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.weight(1f),
                    label = { Text("Display name") }, singleLine = true)
                Button({
                    if (lab.mesh != null) lab.mesh.renameSelf(name)
                    else scope.launch {
                        runCatching { MeshStorage.renameSelf(context, name) }
                            .onFailure { warning = "Could not save display name" }
                    }
                    editingName = false
                    name = ""
                }, enabled = view != null && name.isNotBlank()) { Text("Save") }
            }
        }
        item { SettingsSection("PROFILE & IDENTITY") }
        item { SettingsAction("My public QR", "Share your public identity in person", "Contacts", contacts) }
        item { SettingsAction("Fingerprint", view?.self?.id?.fingerprint()?.take(19)?.plus("…") ?: "Unavailable",
            "Contacts", contacts) }
        item { SettingsSection("NETWORK & PARTICIPATION") }
        item {
            val status = when {
                lab.mesh != null -> "Running · ${view?.neighbors ?: 0} linked nearby"
                lab.active -> "Insecure diagnostic lab active"
                else -> access.blocker ?: "Stopped"
            }
            SettingsAction("Bluetooth mesh", status, "Mesh", meshPage)
        }
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Relay for others", style = MaterialTheme.typography.bodyLarge)
                    Text(if (lab.mesh != null) "Current session: ${if (lab.mesh.relay) "on" else "off"} · changes apply after restart"
                        else "Optional · applies when you next start the mesh",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(relayPreference, setRelayPreference)
            }
        }
        item {
            when {
                lab.mesh != null || lab.active -> OutlinedButton(stop, Modifier.fillMaxWidth()) { Text("Stop mesh") }
                access.blocker == null -> Button({ start(true, relayPreference) }, Modifier.fillMaxWidth()) { Text("Start mesh") }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(requestAccess) { Text("Resolve access") }
                    TextButton(openSettings) { Text("Android settings") }
                }
            }
        }
        item { SettingsSection("PRIVACY & SECURITY") }
        item { SettingsAction("Verified contacts and requests", "Review identities before trusting a sender", "Contacts", contacts) }
        item { SettingsAction("Notification privacy", "Mesh activity only · no names or message text", "Settings", null) }
        item { SettingsAction("Clear local history", "Keeps keys, contacts, pending delivery and replay records", "Settings",
            { confirmClear = true }) }
        item { SettingsSection("APPEARANCE") }
        item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in listOf("system", "light", "dark")) FilterChip(
                selected = theme == option, onClick = { setTheme(option) },
                label = { Text(option.replaceFirstChar(Char::uppercase)) })
        } }
        item { SettingsSection("INFORMATION") }
        item { SettingsAction("Diagnostics", "Local transport and test controls", "Mesh", diagnostics) }
        item { SettingsAction("About Mesh Chat", "Version, creator, links and notices", "Settings", about) }
        item { Text("Experimental Alpha · security and physical acceptance pending",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (warning.isNotEmpty()) item { Text(warning, color = MaterialTheme.colorScheme.error) }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("Clear local history?") },
        text = { Text("Conversations disappear from this phone. Your identity, contacts, pending deliveries and replay protection stay. Copies on other phones remain.") },
        confirmButton = { TextButton({
            if (lab.mesh != null) lab.mesh.clearHistory()
            else scope.launch { runCatching { MeshStorage.clearHistory(context) }
                .onFailure { warning = "Could not clear local history" } }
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

@Composable private fun AboutScreen(back: () -> Unit, notices: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} · build ${it.longVersionCode}" }
    }.getOrDefault("Version unavailable") }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(back) { Text("Back to settings") } }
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
        item { SettingsAction("Dependency notices", "Libraries and licenses used by this build", "Settings", notices) }
        item { Text("Built in Ethiopia", Modifier.fillMaxWidth().padding(top = 20.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable private fun NoticesScreen(back: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { TextButton(back) { Text("Back to About") } }
        item { Text("Project license has not yet been selected. Source visibility does not grant an open-source license.") }
        item { SettingsSection("RUNTIME DEPENDENCIES") }
        item { Text("Google Tink · Apache License 2.0\nZXing Core · Apache License 2.0\nAndroidX Activity, Camera and Compose · Apache License 2.0\nKotlin and kotlinx.coroutines · Apache License 2.0") }
        item { SettingsSection("BUILD & TEST TOOLS") }
        item { Text("JUnit 4 · Eclipse Public License 1.0\nRobolectric · MIT License\nAndroid Gradle Plugin and Gradle · see their respective notices") }
        item { Text("See the source repository for exact dependency versions and upstream license texts.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
