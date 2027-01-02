package org.offlinemesh.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id
import org.offlinemesh.core.Limits
import java.text.DateFormat
import java.util.Date

internal fun time(epoch: Long): String {
    val day = DateFormat.getDateInstance(DateFormat.SHORT)
    val today = day.format(Date()) == day.format(Date(epoch))
    val clock = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epoch))
    return if (today) clock else "${day.format(Date(epoch))} $clock"
}

@Composable
internal fun ChatRow(
    name: String, seed: Int, preview: String, status: String?, created: Long?, unread: Int = 0, open: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clickable(onClick = open)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(name, seed)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (status != null) Text(status, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (created != null) Text(time(created), style = MaterialTheme.typography.labelSmall)
                if (unread > 0) Badge { Text("$unread") }
            }
        }
    }
}

@Composable
internal fun MeshStatus(ui: Ui, controls: MeshControls, start: () -> Unit) {
    val view = ui.view
    when {
        controls.storageError != null -> Text(controls.storageError, color = MaterialTheme.colorScheme.error)
        view == null -> CircularProgressIndicator()
        ui.lab.active && ui.lab.mesh == null ->
            Text("Insecure direct lab is active. Stop it in Diagnostics before starting secure mesh.")
        !ui.lab.active && controls.access.blocker != null -> Column {
            Text(controls.access.blocker)
            Button(controls.requestAccess) { Text("Resolve access") }
        }
        !ui.lab.active -> Column {
            Text("Messages wait on this phone until you start Bluetooth mesh.")
            Button(start) { Text("Start mesh") }
        }
        else -> Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().clickable { ui.nav.tab("Mesh") }) {
            Text("${view.neighbors} linked nearby · open mesh map", Modifier.padding(14.dp),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private class Thread(
    val route: String, val id: Id, val name: String, val preview: String, val created: Long?,
    val status: String?, val kind: String,
)

@Composable
internal fun ChatsScreen(ui: Ui, controls: MeshControls, start: () -> Unit) {
    val view = ui.view
    var query by rememberSaveable { mutableStateOf("") }
    val threads = remember(view) {
        if (view == null) emptyList() else {
            val latest = view.messages.sortedByDescending { it.created }.distinctBy { it.contact }
            val requests = view.unsaved.map { request ->
                val last = latest.firstOrNull { it.contact == request.contact.id }
                Thread("chat/${stableItemKey(request.contact.id)}", request.contact.id, request.display,
                    last?.text ?: "New sender", last?.created,
                    "Message request · ${request.count} of ${SecureEndpoint.MESSAGES}", "Private")
            }
            val waiting = view.unsaved.mapTo(HashSet()) { it.contact.id }
            val groups = view.groups.map { entry ->
                val group = entry.group
                val last = entry.messages.lastOrNull()
                val preview = last?.let { "${view.memberName(group, it.sender)}: ${it.text}" } ?: groupSubtitle(group)
                Thread(group.route, group.id, group.name, preview, last?.created,
                    if (group.status == Membership.INVITED) "Group invitation" else "Private group", "Groups")
            }
            val private = latest.filter { it.contact !in waiting }.map { item ->
                val person = view.person(item.contact)
                val name = person?.display ?: "Removed contact ${Names.short(item.contact)}"
                Thread("chat/${stableItemKey(item.contact)}", item.contact, name, item.text, item.created, when {
                    person?.blocked == true -> "Blocked"
                    item.outgoing -> item.state
                    person?.saved == true -> "Verified contact"
                    else -> "Not in your contacts"
                }, "Private")
            }
            val channels = view.channels.map { entry ->
                val channel = entry.channel
                val last = entry.posts.lastOrNull()
                Thread(channel.route, channel.id, channel.descriptor.name,
                    last?.text ?: channel.descriptor.description.ifEmpty { "No posts yet" }, last?.created,
                    channelSubtitle(channel), "Public")
            }
            requests + (private + groups + channels).sortedByDescending { it.created ?: Long.MAX_VALUE }
        }
    }
    var filter by rememberSaveable { mutableStateOf("All") }
    val shown = threads.filter {
        (filter == "All" || it.kind == filter) && it.name.contains(query.trim(), ignoreCase = true)
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (view != null && view.contacts.isEmpty() && view.messages.isEmpty() && view.groups.isEmpty() &&
                view.channels.isEmpty()) {
                Text("Offline Bluetooth messaging", style = MaterialTheme.typography.titleLarge)
                Text("Add someone by scanning their QR code, then start the mesh. No internet or SIM is used.")
            }
            MeshStatus(ui, controls, start)
        }
        item {
            OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth(),
                label = { Text("Search chats") }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in listOf("All", "Private", "Groups", "Public")) {
                    FilterChip(filter == option, { filter = option }, { Text(option) })
                }
            }
            when (filter) {
                "Groups" -> TextButton({ ui.nav.push("newgroup") }) { Text("New group") }
                "Public" -> TextButton({ ui.nav.push("addchannel") }) { Text("Join or create a public channel") }
                else -> Row {
                    TextButton({ ui.nav.tab("Contacts") }) { Text("New conversation") }
                    TextButton({ ui.nav.push("newgroup") }) { Text("New group") }
                }
            }
        }
        if (shown.isEmpty()) item { Text("No conversations yet") }
        items(shown, key = { it.route }) { thread ->
            ChatRow(thread.name, seed(thread.id), thread.preview, thread.status,
                thread.created, view?.unread?.get(thread.route) ?: 0) { ui.nav.push(thread.route) }
        }
    }
}

@Composable
internal fun MessageList(
    messages: List<ConversationItem>, empty: String, modifier: Modifier,
    open: (ConversationItem) -> Unit, footer: @Composable (ConversationItem) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    val newestFirst = remember(messages) { messages.sortedByDescending { it.created } }
    // Keyed items keep the old position when a message arrives, so follow the newest one explicitly.
    // Someone reading older messages is left where they are.
    LaunchedEffect(newestFirst.firstOrNull()?.id) {
        if (newestFirst.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
    }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(12.dp), reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        if (messages.isEmpty()) item { Text(empty) }
        items(newestFirst, key = { stableItemKey(it.id) }) { message ->
            Column(Modifier.fillMaxWidth().padding(start = if (message.outgoing) 40.dp else 0.dp,
                end = if (message.outgoing) 0.dp else 40.dp),
                horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start) {
                Surface(Modifier.clickable(onClickLabel = "Message info") { open(message) },
                    shape = RoundedCornerShape(18.dp, 18.dp,
                    if (message.outgoing) 4.dp else 18.dp, if (message.outgoing) 18.dp else 4.dp),
                    color = if (message.outgoing) colors.primaryContainer else colors.surfaceVariant) {
                    Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                        message.sender?.let {
                            Text(it, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        }
                        Text(message.text, style = MaterialTheme.typography.bodyLarge)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).background(when {
                                message.state == "Delivered" || message.state == "Received" ||
                                    message.state.startsWith("Delivered to all") -> colors.primary
                                "expired" in message.state || message.state == "Expired" ||
                                    message.state == SPENT -> colors.error
                                message.state == "Forwarded" || message.state == "Sending" -> colors.secondary
                                else -> colors.tertiary
                            }, CircleShape))
                            Text("${time(message.created)} · ${message.state}",
                                style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                message.note?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                footer(message)
            }
        }
    }
}

/** A draft box that clears only after [send] reports the message durably queued. */
@Composable
internal fun Composer(
    key: Any, placeholder: String, enabled: Boolean,
    send: (String, done: () -> Unit, failed: (String) -> Unit) -> Unit,
) {
    var draft by rememberSaveable(key) { mutableStateOf("") }
    var sending by remember(key, enabled) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val checked = remember(draft) { DevelopmentMessagePolicy.validate(draft) }
    error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(draft, { draft = it; error = null }, Modifier.weight(1f), enabled = !sending,
            placeholder = { Text(placeholder) },
            supportingText = if (draft.isNotEmpty() && (checked.error != null || checked.size >= 800)) ({
                Text(checked.error ?: "${checked.size} / ${Limits.TEXT} UTF-8 bytes")
            }) else null,
            isError = checked.error != null && draft.isNotEmpty(), minLines = 1, maxLines = 5)
        Button(onClick = {
            sending = true
            send(draft, { sending = false; draft = "" }, { sending = false; error = it })
        }, enabled = enabled && checked.valid && !sending, modifier = Modifier.heightIn(min = 56.dp)) {
            Text(if (sending) "Saving" else "Send")
        }
    }
}

@Composable
internal fun ConversationScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    val person = view.person(id)
    val request = view.unsaved.firstOrNull { it.contact.id == id }
    val messages = view.messages.filter { it.contact == id }
    Column(Modifier.imePadding().fillMaxSize()) {
        if (request != null && person?.saved != true) RequestCard(ui, request)
        MessageList(messages, "No messages yet", Modifier.weight(1f),
            { ui.nav.push("info/${stableItemKey(it.id)}") })
        val note = Modifier.padding(16.dp)
        when {
            person?.blocked == true -> Row(note, verticalAlignment = Alignment.CenterVertically) {
                Text("You blocked this identity.", Modifier.weight(1f))
                TextButton({ ui.actions.run({ unblock(id) }) }) { Text("Unblock") }
            }
            person?.saved == true -> {
                if (ui.lab.mesh == null) Text("Mesh is stopped · start it to send", Modifier.padding(horizontal = 16.dp))
                Composer(id, "Write a secure message", ui.lab.mesh != null) { draft, done, failed ->
                    ui.actions.run({ send(id, draft) }, failed) { done() }
                }
            }
            request != null -> Text("Save this contact to reply.", note)
            else -> Text("Scan their QR code to add them again.", note)
        }
    }
}

@Composable
private fun RequestCard(ui: Ui, request: Unsaved) {
    val id = request.contact.id
    var confirm by remember { mutableStateOf<String?>(null) }
    val full = request.count >= SecureEndpoint.MESSAGES
    Card(Modifier.fillMaxWidth().padding(12.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (full) "Limit reached: save this contact to receive more"
                else "${request.count} of ${SecureEndpoint.MESSAGES} messages before you must save them",
                style = MaterialTheme.typography.titleSmall,
                color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text("Their name is unproven. Anyone with your QR code can write to you.",
                style = MaterialTheme.typography.bodySmall)
            Fingerprint(id)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ confirm = "save" }) { Text("Save contact") }
                TextButton({ confirm = "ignore" }) { Text("Ignore") }
                TextButton({ confirm = "block" }) { Text("Block") }
            }
        }
    }
    when (confirm) {
        "save" -> Confirm("Save this contact?", "Ask them to open their identity card and compare this " +
            "fingerprint:\n\n${id.fingerprint()}", "It matches · Save", { confirm = null }) {
            ui.actions.run({ saveRequest(id) })
        }
        "ignore" -> Confirm("Ignore this request?", "These messages are deleted from view. They can write again. " +
            "Use Block to refuse this identity.", "Ignore", { confirm = null }) {
            ui.actions.run({ ignore(id) }) { ui.nav.pop() }
        }
        "block" -> Confirm("Block this identity?", "Its messages are deleted from view and refused from now on. " +
            "Someone who creates a new identity is not covered.", "Block", { confirm = null }) {
            ui.actions.run({ block(id) }) { ui.nav.pop() }
        }
    }
}
