package org.offlinemesh.chat

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id

@Composable
internal fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary)

@Composable
internal fun Fingerprint(id: Id) =
    Text(id.fingerprint(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)

@Composable
internal fun Confirm(title: String, text: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) =
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ dismiss(); confirm() }) { Text(action) } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } })

@Composable
private fun PersonRow(name: String, detail: String, id: Id, open: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Card(Modifier.fillMaxWidth().clickable(onClick = open)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(name, seed(id))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

@Composable
internal fun ContactsScreen(ui: Ui) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    var query by rememberSaveable { mutableStateOf("") }
    fun matches(vararg names: String) = names.any { it.contains(query.trim(), ignoreCase = true) }
    val contacts = view.contacts.filter { matches(it.display, it.advertised) }
    val blocked = view.people.filter { !it.saved && it.blocked && matches(it.display) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            PersonRow(view.selfName.ifBlank { "Me" }, "My identity card · tap to show my QR", view.self.id,
                { ui.nav.push("MyCard") })
        }
        item { Button({ ui.nav.push("add") }, Modifier.fillMaxWidth()) { Text("Scan QR · Add contact") } }
        item {
            OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth(),
                label = { Text("Search contacts") }, singleLine = true)
        }
        if (view.unsaved.isNotEmpty()) item { SectionTitle("Message requests") }
        items(view.unsaved.filter { matches(it.display) }, key = { "r" + stableItemKey(it.contact.id) }) { request ->
            PersonRow(request.display, "${request.count} message(s) · name unproven", request.contact.id,
                { ui.nav.chat(request.contact.id) })
        }
        item { SectionTitle("Verified contacts · ${view.contacts.size} of ${Capacity.CONTACTS}") }
        if (view.contacts.isEmpty()) item { Text("No contacts yet. Scan someone's QR code in person.") }
        items(contacts, key = { "c" + stableItemKey(it.id) }) { person ->
            val detail = when {
                person.blocked -> "Blocked"
                person.alias.isNotEmpty() && person.advertised.isNotEmpty() && person.alias != person.advertised ->
                    "Calls themselves ${person.advertised}"
                else -> "Verified"
            }
            PersonRow(person.display, detail, person.id, { ui.nav.chat(person.id) }) {
                TextButton({ ui.nav.person(person.id) }) { Text("Details") }
            }
        }
        if (blocked.isNotEmpty()) item { SectionTitle("Blocked identities") }
        items(blocked, key = { "b" + stableItemKey(it.id) }) { person ->
            PersonRow(person.display, "Blocked · not a contact", person.id, { ui.nav.person(person.id) })
        }
    }
}

@Composable
internal fun PersonScreen(ui: Ui, id: Id) {
    val person = ui.view?.person(id)
    if (person == null) {
        Text("This contact is no longer saved", Modifier.padding(20.dp))
        return
    }
    var alias by rememberSaveable(id) { mutableStateOf(person.alias) }
    var confirmRemove by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(person.display, seed(id), 56)
            Column {
                Text(person.display, style = MaterialTheme.typography.headlineSmall)
                Text(if (person.blocked) "Blocked" else if (person.saved) "Verified contact" else "Not a contact")
            }
        }
        if (person.advertised.isNotEmpty()) Text("Their card says: ${person.advertised}")
        if (person.saved) {
            OutlinedTextField(alias, { alias = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
                label = { Text("Your name for them") }, singleLine = true,
                supportingText = { Text("Only on this phone. Leave empty to use their name.") })
            Button({ ui.actions.run({ rename(id, alias) }) }, enabled = alias.trim() != person.alias) {
                Text("Save name")
            }
        }
        if (person.saved) Row(Modifier.toggleable(person.muted, role = Role.Switch) { muted ->
            ui.actions.run({ mute(id, muted) })
        }, verticalAlignment = Alignment.CenterVertically) {
            Text("Mute notifications", Modifier.weight(1f))
            Switch(person.muted, null)
        }
        SectionTitle("Fingerprint")
        Fingerprint(id)
        Text("Compare it with the one on their phone. A name alone proves nothing.",
            style = MaterialTheme.typography.bodySmall)
        if (person.saved && !person.blocked) {
            Button({ ui.nav.chat(id) }, Modifier.fillMaxWidth()) { Text("Message") }
            OutlinedButton({ ui.nav.push("add/${stableItemKey(id)}") }, Modifier.fillMaxWidth()) {
                Text("Re-verify by scanning their QR")
            }
        }
        HorizontalDivider()
        if (person.blocked) {
            Button({ ui.actions.run({ unblock(id) }) }, Modifier.fillMaxWidth()) { Text("Unblock") }
        } else {
            OutlinedButton({ confirmBlock = true }, Modifier.fillMaxWidth()) { Text("Block") }
        }
        if (person.saved) TextButton({ confirmRemove = true }) { Text("Remove contact") }
    }
    if (confirmBlock) Confirm("Block ${person.display}?", "Messages from this identity are refused and never " +
        "notify you. Someone who creates a new identity is not covered by this block.", "Block",
        { confirmBlock = false }) { ui.actions.run({ block(id) }) }
    if (confirmRemove) Confirm("Remove ${person.display}?", "Your conversation stays on this phone. Queued " +
        "messages to them pause. If they write again it appears as a message request.", "Remove",
        { confirmRemove = false }) { ui.actions.run({ remove(id) }) { ui.nav.pop() } }
}

@Composable
internal fun QrImage(text: String, description: String) {
    val image = remember(text) {
        Bitmap.createBitmap(qrPixels(text, 720), 720, 720, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Surface(color = androidx.compose.ui.graphics.Color.White, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()) {
        Image(image, description, Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(8.dp))
    }
}

@Composable
internal fun MyCardScreen(ui: Ui) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    var name by rememberSaveable { mutableStateOf(if (view.selfName == "You") "" else view.selfName) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        QrImage(view.card, "My identity card QR")
        OutlinedTextField(name, { name = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
            label = { Text("Display name on my card") }, singleLine = true)
        Button({ ui.actions.run({ renameSelf(name) }) },
            enabled = Names.clean(name) != null && name.trim() != view.selfName) { Text("Save name") }
        SectionTitle("My fingerprint")
        Fingerprint(view.self.id)
        Text("The card holds your public keys and display name, signed by your identity. It holds no private " +
            "keys or messages. Anyone who scans it can send you a message request.",
            style = MaterialTheme.typography.bodySmall)
    }
}

/** [expected] is set when re-verifying one particular contact. */
@Composable
internal fun AddContactScreen(ui: Ui, expected: Id?) {
    val view = ui.view ?: return Text("Opening local identity…", Modifier.padding(20.dp))
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var warning by rememberSaveable { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        if (!it) warning = "Camera access is needed to scan a QR code"
    }
    val scanned = remember(code) { code?.let { runCatching { IdentityCard.parse(it) }.getOrNull() } }
    fun scan() { code = null; warning = ""; camera.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(Unit) { if (code == null && !scanning && warning.isEmpty()) scan() }

    if (scanned == null) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Point the rear camera at their QR code")
            if (scanning) Scanner(Modifier.fillMaxWidth().weight(1f)) { result ->
                scanning = false
                if (result == null) warning = "Camera unavailable"
                else if (runCatching { IdentityCard.parse(result) }.isSuccess) code = result
                else warning = "That is not a valid Mesh Chat identity code"
            }
            if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
            if (!scanning) Button({ scan() }) { Text("Scan again") }
        }
        return
    }
    val id = scanned.contact.id
    val existing = view.person(id)
    val clash = if (existing?.saved == true) null else expected?.takeIf { it != id }?.let(view::person)
        ?: view.contacts.firstOrNull { it.id != id && scanned.name.isNotEmpty() &&
            (it.advertised.equals(scanned.name, true) || it.display.equals(scanned.name, true)) }
    var alias by rememberSaveable(code) { mutableStateOf(existing?.alias.orEmpty()) }
    var confirmReplace by remember { mutableStateOf(false) }
    fun save(replacing: Id?) {
        ui.actions.run({ addContact(scanned, alias, replacing) }) {
            ui.nav.replace("chat/${stableItemKey(id)}")
        }
    }
    // The buttons are outside the scrolling part, so they are always reachable.
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val label = scanned.name.ifEmpty { "No name on this code" }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(label, seed(id), 56)
                Column {
                    Text(label, style = MaterialTheme.typography.headlineSmall)
                    Text(if (scanned.signed) "Name signed by this identity · not proof of who they are"
                        else "Code from an older version · carries no name",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Fingerprint(id)
            Text("Compare this fingerprint with the one on their phone before saving.")
            if (expected != null && expected != id) Text("This code is NOT the identity you were re-verifying.",
                color = MaterialTheme.colorScheme.error)
            if (expected == id) Text("The fingerprint matches the saved contact.",
                color = MaterialTheme.colorScheme.primary)
            if (existing?.saved == true) Text("Already in your contacts as ${existing.display}.")
            if (id == view.self.id) Text("This is your own card.", color = MaterialTheme.colorScheme.error)
            if (existing?.blocked == true) Text("You blocked this identity. Unblock it first.",
                color = MaterialTheme.colorScheme.error)
            if (clash != null) Text("${clash.display} is saved with a different key. A matching name does not " +
                "make this the same person. Replace only if they told you in person that their key changed.",
                color = MaterialTheme.colorScheme.error)
            OutlinedTextField(alias, { alias = it.take(Capacity.NAME_CHARS) }, Modifier.fillMaxWidth(),
                label = { Text("Your name for them (optional)") }, singleLine = true)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            val allowed = id != view.self.id && existing?.blocked != true
            Button({ save(null) }, Modifier.fillMaxWidth(), enabled = allowed) {
                Text(when {
                    existing?.saved == true -> "Update and open conversation"
                    clash != null -> "Save as a separate contact"
                    else -> "Verify and save"
                })
            }
            if (clash != null && allowed) OutlinedButton({ confirmReplace = true }, Modifier.fillMaxWidth()) {
                Text("Replace ${clash.display} with this key")
            }
            TextButton({ scan() }) { Text("Scan a different code") }
        }
    }
    if (confirmReplace && clash != null) Confirm("Replace the key for ${clash.display}?",
        "New fingerprint:\n${id.fingerprint()}\n\nOld fingerprint:\n${clash.id.fingerprint()}\n\n" +
            "Earlier messages stay with the old identity.", "Replace", { confirmReplace = false }) { save(clash.id) }
}
