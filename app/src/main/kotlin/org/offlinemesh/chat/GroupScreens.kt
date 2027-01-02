package org.offlinemesh.chat

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id

/** A member's name: my own name for a contact, otherwise the unverified name in the owner's list. */
internal fun MeshView.memberName(group: Group, id: Id): String = when {
    id == self.id -> "You"
    else -> person(id)?.takeIf { it.saved }?.display
        ?: group.member(id)?.name?.ifEmpty { null }
        ?: "Member ${Names.short(id)}"
}

internal fun groupSubtitle(group: Group) = when {
    group.closed -> "Private group · closed"
    group.status == Membership.INVITED -> "Private group · invitation"
    group.status == Membership.LEFT -> "Private group · you left"
    group.status == Membership.REMOVED -> "Private group · you were removed"
    else -> "Private group · ${group.members.count { it.joined }} of ${group.members.size} joined"
}

@Composable
internal fun NewGroupScreen(ui: Ui) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    var name by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    val contacts = view.contacts.filter { !it.blocked }
    val room = Capacity.GROUP_MEMBERS - 1
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                OutlinedTextField(name, { name = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
                    label = { Text("Group name") }, singleLine = true)
                Text("Choose up to $room verified contacts. Each must accept. Members see each other's public " +
                    "keys and card names.", style = MaterialTheme.typography.bodySmall)
            }
            if (contacts.isEmpty()) item { Text("Add a contact first.") }
            items(contacts, key = { stableItemKey(it.id) }) { person ->
                val key = stableItemKey(person.id)
                val selected = key in chosen
                fun toggle() { chosen = if (selected) chosen - key else if (chosen.size < room) chosen + key else chosen }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    selected, enabled = selected || chosen.size < room, role = Role.Checkbox) { toggle() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(selected, null, enabled = selected || chosen.size < room)
                    Text(person.display)
                }
            }
        }
        Button({
            busy = true
            ui.actions.run({ createGroup(name, chosen.mapNotNull(::idFromKey)) }, ended = { busy = false }) {
                ui.nav.replace("group/${stableItemKey(it)}")
            }
        }, Modifier.fillMaxWidth().padding(16.dp),
            enabled = !busy && Names.clean(name) != null && chosen.isNotEmpty()) {
            Text("Create and invite ${chosen.size}")
        }
    }
}

@Composable
internal fun GroupScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    val entry = view.groups.firstOrNull { it.group.id == id }
        ?: return Text("This group is no longer on this phone", Modifier.padding(20.dp))
    val group = entry.group
    val messages = entry.messages.map { item ->
        ConversationItem(item.key, item.sender, item.text, item.created, item.outgoing, item.status, item.status,
            sender = if (item.outgoing) null else view.memberName(group, item.sender))
    }
    Column(Modifier.imePadding().fillMaxSize()) {
        if (group.status == Membership.INVITED && !group.closed) {
            Card(Modifier.fillMaxWidth().padding(12.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${view.memberName(group, group.owner)} invited you",
                        style = MaterialTheme.typography.titleSmall)
                    Text("If you accept, ${group.members.size} members can see your public key and card name.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ ui.actions.run({ acceptGroup(id) }) }) { Text("Accept") }
                        TextButton({ ui.actions.run({ leaveGroup(id) }) { ui.nav.pop() } }) { Text("Decline") }
                    }
                }
            }
        }
        // Keys are shared between messages and rows, so tapping opens delivery details for that message.
        MessageList(messages, "No messages yet", Modifier.weight(1f),
            { ui.nav.push("ginfo/${stableItemKey(id)}:${stableItemKey(it.id)}") })
        val note = Modifier.padding(16.dp)
        val others = group.members.count { it.joined && it.id != view.self.id }
        when {
            group.closed || group.status == Membership.REMOVED || group.status == Membership.LEFT ->
                Text("You can no longer send here. Earlier messages stay on this phone.", note)
            group.status == Membership.INVITED -> Text("Accept the invitation to take part.", note)
            others == 0 -> Text("Waiting for someone else to join.", note)
            else -> {
                if (ui.lab.mesh == null) Text("Mesh is stopped · start it to send", Modifier.padding(horizontal = 16.dp))
                Composer(id, "Message the group", ui.lab.mesh != null) { draft, done, failed ->
                    ui.actions.run({ sendGroup(id, draft) }, failed) { done() }
                }
            }
        }
    }
}

@Composable
internal fun GroupMessageScreen(ui: Ui, group: Id, message: Id) {
    val view = ui.view ?: return
    val entry = view.groups.firstOrNull { it.group.id == group } ?: return
    val item = entry.messages.firstOrNull { it.key == message } ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.text, style = MaterialTheme.typography.bodyLarge)
        Text("Created ${time(item.created)} on the sender's clock")
        if (!item.outgoing) {
            Text("From ${view.memberName(entry.group, item.sender)}")
        } else {
            Text(item.status, style = MaterialTheme.typography.titleMedium)
            SectionTitle("Each recipient")
            for (copy in item.copies) {
                Card(Modifier.fillMaxWidth().clickable { ui.nav.push("info/${stableItemKey(copy.envelope)}") }) {
                    Column(Modifier.padding(14.dp)) {
                        Text(view.memberName(entry.group, copy.to), style = MaterialTheme.typography.titleSmall)
                        Text("${copy.state} · reference ${copy.envelope.tag()}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupInfoScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return
    val group = view.groups.firstOrNull { it.group.id == id }?.group
        ?: return Text("This group is no longer on this phone", Modifier.padding(20.dp))
    val owner = group.owner == view.self.id
    var name by rememberSaveable(id) { mutableStateOf(group.name) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var adding by remember { mutableStateOf(false) }
    val finished = group.closed || group.status == Membership.LEFT || group.status == Membership.REMOVED
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(group.name, seed(id), 56)
            Column {
                Text(group.name, style = MaterialTheme.typography.headlineSmall)
                Text(groupSubtitle(group))
            }
        }
        if (owner && !group.closed) {
            OutlinedTextField(name, { name = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
                label = { Text("Group name") }, singleLine = true)
            Button({ ui.actions.run({ renameGroup(id, name) }) },
                enabled = Names.clean(name) != null && name.trim() != group.name) { Text("Rename") }
        }
        Row(Modifier.toggleable(group.muted, role = Role.Switch) { muted -> ui.actions.run({ muteGroup(id, muted) }) },
            verticalAlignment = Alignment.CenterVertically) {
            Text("Mute notifications", Modifier.weight(1f))
            Switch(group.muted, null)
        }
        SectionTitle("Members · ${group.members.size} of ${Capacity.GROUP_MEMBERS}")
        for (member in group.members) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val label = view.memberName(group, member.id)
                Avatar(label, seed(member.id), 36)
                Column(Modifier.weight(1f)) {
                    Text(label)
                    Text(listOfNotNull(
                        if (member.id == group.owner) "Owner" else if (member.joined) "Joined" else "Invited",
                        if (member.id == view.self.id) null
                        else if (view.person(member.id)?.saved == true) "your contact" else "not your contact",
                        if (view.person(member.id)?.blocked == true) "blocked" else null,
                        Names.short(member.id),
                    ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                if (owner && !group.closed && member.id != view.self.id) TextButton({
                    confirm = "Remove $label? Messages they already received stay with them." to
                        { ui.actions.run({ removeMember(id, member.id) }) }
                }) { Text("Remove") }
            }
        }
        if (owner && !group.closed) {
            val candidates = view.contacts.filter { !it.blocked && group.member(it.id) == null }
            if (group.members.size < Capacity.GROUP_MEMBERS && candidates.isNotEmpty()) {
                OutlinedButton({ adding = !adding }, Modifier.fillMaxWidth()) { Text("Add a contact") }
                if (adding) for (person in candidates) TextButton({
                    adding = false
                    ui.actions.run({ addMember(id, person.id) })
                }) { Text(person.display) }
            }
            OutlinedButton({ ui.actions.run({ resendGroup(id) }) }, Modifier.fillMaxWidth()) {
                Text("Send membership again")
            }
            Text("Invitations expire after 24 hours. Send them again if someone was away.",
                style = MaterialTheme.typography.bodySmall)
            TextButton({
                confirm = "Close this group for everyone? It cannot be reopened." to { ui.actions.run({ closeGroup(id) }) }
            }) { Text("Close group") }
        }
        if (!owner && !finished && group.status == Membership.JOINED) {
            if (group.member(view.self.id)?.joined != true) {
                Text("Waiting for the owner to confirm that you joined.")
                OutlinedButton({ ui.actions.run({ acceptGroup(id) }) }) { Text("Send my answer again") }
            }
            TextButton({
                confirm = "Leave this group? Your history stays on this phone." to { ui.actions.run({ leaveGroup(id) }) }
            }) { Text("Leave group") }
        }
        if (finished) TextButton({
            confirm = "Delete this group and its messages from this phone?" to
                { ui.actions.run({ deleteGroup(id) }) { ui.nav.tab("Chats") } }
        }) { Text("Delete from this phone") }
        Text("Each message is encrypted separately to every member. Membership changes reach disconnected " +
            "phones only when messages can.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    confirm?.let { (question, action) -> Confirm("Please confirm", question, "Continue", { confirm = null }, action) }
}
