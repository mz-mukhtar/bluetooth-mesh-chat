package org.offlinemesh.chat

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import android.content.Context
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import org.offlinemesh.core.Id
import java.util.Base64

/** Full immutable ID as a Compose key; hashCode can collide for attacker-chosen IDs. */
internal fun stableItemKey(id: Id): String = Base64.getUrlEncoder().withoutPadding().encodeToString(id.bytes())

internal fun idFromKey(key: String): Id? = runCatching { Id(Base64.getUrlDecoder().decode(key)) }.getOrNull()

private val TABS = listOf("Chats", "Contacts", "Mesh", "Settings")
private val KEPT = listOf("chat", "group", "channel")

/** A small back stack of "page" or "page/argument" strings that survives recreation. */
internal class Nav(private val state: MutableState<String>) {
    private val stack get() = state.value.split('\n')
    val route get() = stack.last()
    val page get() = route.substringBefore('/')
    val argument get() = route.substringAfter('/', "")
    val isRoot get() = stack.size == 1
    fun push(route: String) { if (route != this.route) state.value = (stack + route).takeLast(12).joinToString("\n") }
    fun replace(route: String) { state.value = (stack.dropLast(1) + route).joinToString("\n") }
    fun tab(name: String) { state.value = name }
    /** Open a conversation from outside the app's own screens. */
    fun open(route: String) { state.value = "Chats\n$route" }
    fun pop() { state.value = stack.dropLast(1).ifEmpty { listOf("Chats") }.joinToString("\n") }
    fun chat(id: Id) = push("chat/${stableItemKey(id)}")
    fun person(id: Id) = push("person/${stableItemKey(id)}")
}

/** Durable edits from the screens. Refusals are shown to the user in their own words. */
internal class Actions(
    private val context: Context,
    private val mesh: MeshSession?,
    private val report: (String) -> Unit,
) {
    fun <T> run(
        action: Workspace.() -> T, failed: (String) -> Unit = report, ended: () -> Unit = {},
        done: (T) -> Unit = {},
    ) {
        MeshStorage.scope.launch {
            runCatching { MeshStorage.perform(context, mesh, action) }.fold(done) { error ->
                failed((error as? Refused)?.message ?: "Could not save that change")
            }
            ended()
        }
    }
}

/** What every screen needs. */
internal class Ui(val view: MeshView?, val lab: LabState, val actions: Actions, val nav: Nav)

/** Process-level choices that need the Android activity. */
internal class MeshControls(
    val access: LabAccess,
    val storageError: String?,
    val start: (Boolean, Boolean) -> Unit,
    val stop: () -> Unit,
    val requestAccess: () -> Unit,
    val openSettings: () -> Unit,
)

@Composable
internal fun MessengerScreen(
    lab: LabState, controls: MeshControls, requested: String?, consumed: () -> Unit,
    diagnostics: @Composable () -> Unit,
) {
    val stored by MeshStorage.last.collectAsState()
    val active by lab.mesh?.view?.collectAsState() ?: remember { mutableStateOf(null) }
    val view = active ?: stored
    val nav = Nav(rememberSaveable { mutableStateOf("Chats") })
    val context = LocalContext.current
    val uiSettings = remember(context) { UiPreferences(context) }
    var theme by rememberSaveable { mutableStateOf(uiSettings.theme) }
    var relayPreference by rememberSaveable { mutableStateOf(uiSettings.relay) }
    val snackbar = remember { SnackbarHostState() }
    val saved = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val actions = remember(context, lab.mesh) {
        Actions(context.applicationContext, lab.mesh) { scope.launch { snackbar.showSnackbar(it) } }
    }
    val ui = Ui(view, lab, actions, nav)
    LaunchedEffect(requested) {
        if (requested != null) {
            nav.open(requested)
            consumed()
        }
    }
    MarkRead(ui)
    val dark = when (theme) {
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
    BackHandler(!nav.isRoot || nav.route != "Chats") { if (nav.isRoot) nav.tab("Chats") else nav.pop() }
    MeshTheme(dark) {
        Scaffold(
            topBar = { TopBar(ui) },
            snackbarHost = { SnackbarHost(snackbar, Modifier.imePadding()) },
            bottomBar = {
                if (nav.page in TABS) NavigationBar {
                    val unread = view?.unread?.values?.sum() ?: 0
                    for (name in TABS) NavigationBarItem(selected = nav.page == name, onClick = { nav.tab(name) },
                        icon = {
                            BadgedBox({ if (name == "Chats" && unread > 0) Badge { Text("$unread") } }) { TabIcon(name) }
                        }, label = { Text(name) })
                }
            },
        ) { inset ->
            // Consuming the insets keeps imePadding from adding the navigation bar a second time.
            Box(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                    val id = idFromKey(nav.argument)
                    val page: @Composable () -> Unit = { when (nav.page) {
                        "Chats" -> ChatsScreen(ui, controls) { controls.start(true, relayPreference) }
                        "Contacts" -> ContactsScreen(ui)
                        "Mesh" -> MeshScreen(ui, controls, relayPreference)
                        "Settings" -> SettingsScreen(ui, controls, theme ?: "system", { theme = it; uiSettings.theme = it },
                            relayPreference, { relayPreference = it; uiSettings.relay = it })
                        "chat" -> if (id != null) ConversationScreen(ui, id)
                        "person" -> if (id != null) PersonScreen(ui, id)
                        "add" -> AddContactScreen(ui, id)
                        "MyCard" -> MyCardScreen(ui)
                        "info" -> if (id != null) MessageInfoScreen(ui, id)
                        "newgroup" -> NewGroupScreen(ui)
                        "addchannel" -> AddChannelScreen(ui)
                        "channel" -> if (id != null) ChannelScreen(ui, id)
                        "channelinfo" -> if (id != null) ChannelInfoScreen(ui, id)
                        "group" -> if (id != null) GroupScreen(ui, id)
                        "groupinfo" -> if (id != null) GroupInfoScreen(ui, id)
                        "ginfo" -> {
                            val group = idFromKey(nav.argument.substringBefore(':'))
                            val message = idFromKey(nav.argument.substringAfter(':'))
                            if (group != null && message != null) GroupMessageScreen(ui, group, message)
                        }
                        "About" -> AboutScreen(ui)
                        "Notices" -> NoticesScreen()
                        else -> diagnostics()
                    } }
                    // Forms start fresh each time; lists and conversations keep their place.
                    if (nav.page in TABS || nav.page in KEPT) {
                        saved.SaveableStateProvider(nav.route) { page() }
                    } else page()
                }
            }
        }
    }
}

/** While a conversation is on screen and resumed, it is read and does not notify. */
@Composable
private fun MarkRead(ui: Ui) {
    val route = ui.nav.route
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { source, _ ->
            resumed = source.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(route, resumed) {
        Foreground.conversation = route.takeIf { resumed }
        onDispose { Foreground.conversation = null }
    }
    val unread = ui.view?.unread?.get(route) ?: 0
    LaunchedEffect(route, unread, resumed) {
        if (resumed && unread > 0) ui.actions.run({
            val categories = markRead(route)
            Notifier(context.applicationContext).read(route, categories, vault.inbox)
        })
    }
}

@Composable
private fun TopBar(ui: Ui) {
    val nav = ui.nav
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        if (nav.page in TABS) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.ic_mesh_mark), "Mesh Chat logo", Modifier.size(34.dp))
                    Text("Mesh Chat", style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(
                        if (ui.lab.mesh != null) MaterialTheme.colorScheme.primary
                        else if (ui.lab.active) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.outline, CircleShape))
                    Text(when {
                        ui.lab.mesh != null -> "Mesh active · relay ${if (ui.lab.mesh.relay) "on" else "off"}"
                        ui.lab.active -> "Insecure direct lab active"
                        else -> "Mesh stopped"
                    }, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            val header = header(ui)
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 8.dp).heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton({ nav.pop() }, Modifier.semantics { contentDescription = "Back" }) {
                    Text("←", style = MaterialTheme.typography.headlineSmall)
                }
                if (header.seed != null) Avatar(header.title, header.seed, 40)
                Column(Modifier.weight(1f)) {
                    Text(header.title, style = MaterialTheme.typography.titleLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (header.subtitle != null) Text(header.subtitle, style = MaterialTheme.typography.labelMedium,
                        color = header.tone ?: MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (header.action != null) TextButton({ header.open?.invoke() }) { Text(header.action) }
            }
        }
    }
}

/** The single toolbar of a subpage. Conversations add no second header below it. */
private class Header(
    val title: String, val subtitle: String? = null, val seed: Int? = null,
    val tone: androidx.compose.ui.graphics.Color? = null,
    val action: String? = null, val open: (() -> Unit)? = null,
)

@Composable
private fun header(ui: Ui): Header {
    val nav = ui.nav
    val id = idFromKey(nav.argument)
    val colors = MaterialTheme.colorScheme
    return when (nav.page) {
        "chat" -> {
            if (id == null) return Header("Conversation")
            val person = ui.view?.person(id)
            val request = ui.view?.unsaved?.firstOrNull { it.contact.id == id }
            val details = { nav.person(id) }
            when {
                person?.blocked == true -> Header(person.display, "Blocked", seed(id), colors.error, "Details", details)
                person?.saved == true -> Header(person.display, "Verified contact", seed(id), colors.primary, "Details", details)
                request != null -> Header(request.display, "Message request · name unproven", seed(id), colors.tertiary)
                else -> Header("Removed contact", "Not in your contacts", seed(id))
            }
        }
        "person" -> Header("Contact details")
        "info", "ginfo" -> Header("Message info")
        "newgroup" -> Header("New private group")
        "addchannel" -> Header("Public channels")
        "channelinfo" -> Header("Channel information")
        "channel" -> {
            val channel = ui.view?.channels?.firstOrNull { it.channel.id == id }?.channel
            if (id == null || channel == null) Header("Channel")
            else Header(channel.descriptor.name, channelSubtitle(channel), seed(id), colors.error, "Details") {
                nav.push("channelinfo/${stableItemKey(id)}")
            }
        }
        "groupinfo" -> Header("Group information")
        "group" -> {
            val group = ui.view?.groups?.firstOrNull { it.group.id == id }?.group
            if (id == null || group == null) Header("Group")
            else Header(group.name, groupSubtitle(group), seed(id), action = "Details",
                open = { nav.push("groupinfo/${stableItemKey(id)}") })
        }
        "add" -> Header("Add contact")
        "MyCard" -> Header("My identity card")
        "About" -> Header("About Mesh Chat")
        "Notices" -> Header("Dependency notices")
        else -> Header("Diagnostics")
    }
}

internal fun seed(id: Id) = id.bytes().fold(0) { total, byte -> total * 31 + byte }
