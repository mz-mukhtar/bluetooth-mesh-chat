package org.offlinemesh.chat

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id

internal fun channelSubtitle(channel: Channel) =
    if (channel.descriptor.announcement) "Public announcements · not private" else "Public discussion · not private"

@Composable
internal fun AddChannelScreen(ui: Ui) {
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    var announcement by rememberSaveable { mutableStateOf(true) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        if (!it) warning = "Camera access is needed to scan a QR code"
    }
    var busy by remember { mutableStateOf(false) }
    val found = remember(code) { PublicContent.fromCode(code)?.first }
    fun open(id: Id) = ui.nav.replace("channel/${stableItemKey(id)}")
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Join a channel")
        Text("Scan or paste a channel code. Public channels are readable by anyone who takes part. " +
            "With relaying on, your phone also passes on other people's posts in channels you join.",
            style = MaterialTheme.typography.bodySmall)
        if (scanning) {
            Scanner(Modifier.fillMaxWidth().height(280.dp)) { result ->
                scanning = false
                if (result != null && PublicContent.fromCode(result) != null) code = result
                else warning = "That is not a Mesh Chat channel code"
            }
            TextButton({ scanning = false }) { Text("Cancel scanning") }
        } else OutlinedButton({ warning = ""; camera.launch(Manifest.permission.CAMERA) }) { Text("Scan channel QR") }
        OutlinedTextField(code, { code = it.take(2000); warning = "" }, Modifier.fillMaxWidth(),
            label = { Text("Channel code") }, maxLines = 3)
        if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
        if (found != null) {
            Text(found.name, style = MaterialTheme.typography.titleLarge)
            Text(if (found.announcement) "Announcements · only its publishers post" else "Open discussion")
            if (found.description.isNotEmpty()) Text(found.description)
            Text("Owner fingerprint", style = MaterialTheme.typography.labelMedium)
            Fingerprint(found.owner.id)
            Button({ busy = true; ui.actions.run({ joinChannel(code) }, ended = { busy = false }) { open(it) } },
                Modifier.fillMaxWidth(), enabled = !busy) { Text("Join") }
        } else if (code.isNotBlank()) Text("Not a valid channel code", color = MaterialTheme.colorScheme.error)
        HorizontalDivider()
        SectionTitle("Create a channel")
        OutlinedTextField(name, { name = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
            label = { Text("Channel name") }, singleLine = true)
        OutlinedTextField(about, { about = it.take(160) }, Modifier.fillMaxWidth(),
            label = { Text("Description (optional)") }, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(announcement, { announcement = true }, { Text("Announcements") })
            FilterChip(!announcement, { announcement = false }, { Text("Discussion") })
        }
        Button({
            busy = true
            ui.actions.run({ createChannel(name, about, announcement) }, ended = { busy = false }) { open(it) }
        }, Modifier.fillMaxWidth(), enabled = !busy && Names.clean(name) != null) { Text("Create public channel") }
    }
}

/** The first post of a visit, waiting for the user to confirm that it is public. */
private class PendingPost(val text: String, val publish: () -> Unit, val cancel: () -> Unit)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    val entry = view.channels.firstOrNull { it.channel.id == id }
        ?: return Text("You are not in this channel", Modifier.padding(20.dp))
    val descriptor = entry.channel.descriptor
    var pending by remember { mutableStateOf<PendingPost?>(null) }
    var blocking by remember { mutableStateOf<PostItem?>(null) }
    var warned by rememberSaveable(id) { mutableStateOf(false) }
    Column(Modifier.imePadding().fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
            Text("PUBLIC · anyone taking part can read this. Names are unverified. Press and hold a post to block.",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onErrorContainer)
        }
        val list = rememberLazyListState()
        LaunchedEffect(entry.posts.lastOrNull()?.id) {
            if (entry.posts.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(12.dp), reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
            if (entry.posts.isEmpty()) item { Text("No posts yet") }
            items(entry.posts.asReversed(), key = { stableItemKey(it.id) }) { post ->
                val person = view.person(post.author)
                val author = when {
                    post.outgoing -> "You"
                    person?.saved == true -> person.display
                    else -> post.authorName.ifEmpty { "Unnamed" } + " · unverified " + Names.short(post.author)
                }
                val press = if (post.outgoing) Modifier else Modifier.combinedClickable(
                    onLongClickLabel = "Block this author", onLongClick = { blocking = post }, onClick = {})
                Card(Modifier.fillMaxWidth().then(press)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(author + if (post.author == descriptor.owner.id) " · owner" else "",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(post.text, style = MaterialTheme.typography.bodyLarge)
                        Text(time(post.created) + if (post.links > 0) " · ${post.links} reported link(s)" else "",
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (descriptor.allows(view.self.id)) {
            if (ui.lab.mesh == null) Text("Mesh is stopped · posts spread after you start it",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            Composer(id, "Write a PUBLIC post", true) { draft, done, failed ->
                val publish = { ui.actions.run({ post(id, draft) }, failed) { done() } }
                if (warned) publish()
                else pending = PendingPost(draft, publish) { failed("Not posted") }
            }
        } else Text("Only this channel's publishers can post.", Modifier.padding(16.dp))
    }
    pending?.let { draft ->
        val cancel = { pending = null; draft.cancel() }
        AlertDialog(onDismissRequest = cancel, title = { Text("Post publicly?") }, text = {
            Text("Anyone taking part can read this and pass it on. It carries your card name and public key, " +
                "and cannot be deleted from other phones.\n\n${draft.text.take(200)}")
        }, confirmButton = {
            TextButton({ pending = null; warned = true; draft.publish() }) { Text("Post publicly") }
        }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
    }
    blocking?.let { post ->
        Confirm("Block this author?", "Their posts are removed and refused, and they cannot message you. " +
            "Someone with a new identity is not covered.", "Block", { blocking = null }) {
            ui.actions.run({ block(post.author) })
        }
    }
}

@Composable
internal fun ChannelInfoScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return
    val channel = view.channels.firstOrNull { it.channel.id == id }?.channel
        ?: return Text("You are not in this channel", Modifier.padding(20.dp))
    val descriptor = channel.descriptor
    val context = LocalContext.current
    val code = remember(channel) { PublicContent.code(channel.bytes) }
    val owner = descriptor.owner.id == view.self.id
    var leaving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(descriptor.name, style = MaterialTheme.typography.headlineSmall)
        Text(channelSubtitle(channel))
        if (descriptor.description.isNotEmpty()) Text(descriptor.description)
        Row(Modifier.toggleable(channel.notify, role = Role.Switch) { on -> ui.actions.run({ notifyChannel(id, on) }) },
            verticalAlignment = Alignment.CenterVertically) {
            Text("Notify me about new posts", Modifier.weight(1f))
            Switch(channel.notify, null)
        }
        SectionTitle("Share this channel")
        QrImage(code, "Public channel QR code")
        OutlinedButton({
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
            runCatching { context.startActivity(Intent.createChooser(share, "Share channel code")) }
        }, Modifier.fillMaxWidth()) { Text("Share channel code") }
        SectionTitle("Owner")
        Fingerprint(descriptor.owner.id)
        if (descriptor.announcement && owner) {
            SectionTitle("Publishers · up to ${PublicContent.PUBLISHERS} besides you")
            for (person in view.contacts.filter { !it.blocked }) {
                val allowed = person.id in descriptor.publishers
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(allowed, role = Role.Checkbox) { on ->
                    ui.actions.run({ setPublisher(id, person.id, on) })
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(allowed, null)
                    Text(person.display)
                }
            }
            Text("Phones that have not received the new list keep the old one.",
                style = MaterialTheme.typography.bodySmall)
        }
        TextButton({ leaving = true }) { Text("Leave channel") }
    }
    if (leaving) Confirm("Leave ${descriptor.name}?", "Its posts are deleted from this phone.", "Leave",
        { leaving = false }) { ui.actions.run({ leaveChannel(id) }) { ui.nav.tab("Chats") } }
}
