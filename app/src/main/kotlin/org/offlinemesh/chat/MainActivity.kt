package org.offlinemesh.chat

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.FixtureKind
import org.offlinemesh.core.PeerHandle

class MainActivity : ComponentActivity() {
    private var access by mutableStateOf(LabAccess(emptyList(), null))
    private var storageError by mutableStateOf<String?>(null)
    private var requestedRoute by mutableStateOf<String?>(null)
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refresh()
        // Android shows no dialog after a lasting denial, so the button would otherwise do nothing.
        if (result.any { !it.value && !shouldShowRequestPermissionRationale(it.key) }) openSettings()
    }
    private val enableBluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity keeps its own screen instead of reopening the notification again.
        if (savedInstanceState == null) requestedRoute = routeFrom(intent)
        refresh()
        lifecycleScope.launch {
            if (LabConsole.state.value.mesh == null) {
                runCatching { MeshStorage.load(this@MainActivity) }
                    .onFailure { storageError = "Protected identity unavailable. Check device unlock and storage." }
            }
        }
        setContent {
            val state by LabConsole.state.collectAsState()
            run {
                MessengerScreen(state, MeshControls(access, storageError, ::enableLab,
                    { command(LabService.STOP) }, ::requestAccess, ::openSettings),
                    requestedRoute, { requestedRoute = null }) {
                    LabScreen(state, access, ::enableLab, { command(LabService.STOP) },
                        ::requestAccess, ::openSettings,
                        { peer, kind -> command(LabService.SEND, peer, kind) },
                        { peer, mode -> command(LabService.ARM, peer, mode = mode) },
                        { command(LabService.CANCEL) })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeFrom(intent)?.let { requestedRoute = it }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        access = inspectLabAccess(this)
    }

    private fun enableLab(secure: Boolean, relay: Boolean) {
        refresh()
        if (access.blocker == null) command(LabService.START, secure = secure, relay = relay)
    }

    private fun requestAccess() {
        val missing = missingNearby()
        when {
            missing.isNotEmpty() -> permissions.launch(missing)
            missingNotificationPermission() -> permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            access.blocker == "Bluetooth is off" -> {
                try {
                    enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (_: SecurityException) {
                    refresh()
                }
            }
            else -> openSettings()
        }
    }

    private fun openSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun command(
        action: String, peer: PeerHandle? = null, kind: FixtureKind? = null, mode: LockMode? = null,
        secure: Boolean = false, relay: Boolean = false,
    ) {
        val intent = Intent(this, LabService::class.java).setAction(action)
        intent.putExtra(LabService.SECURE, secure).putExtra(LabService.RELAY, relay)
        peer?.let { intent.putExtra(LabService.PEER, it.value) }
        kind?.let { intent.putExtra(LabService.KIND, it.ordinal) }
        mode?.let { intent.putExtra(LabService.MODE, it.ordinal) }
        try {
            // This screen is visible, so startService is allowed. The service then enters the foreground
            // itself and can still stop safely if that fails. startForegroundService would crash the app.
            startService(intent)
        } catch (_: SecurityException) {
            LabConsole.note("Android blocked the lab command · check permissions")
            refresh()
        } catch (_: IllegalStateException) {
            LabConsole.note("Android blocked the lab command · open the foreground lab screen")
            refresh()
        }
    }
}

@Composable
private fun LabScreen(
    state: LabState,
    access: LabAccess,
    start: (Boolean, Boolean) -> Unit,
    stop: () -> Unit,
    requestAccess: () -> Unit,
    openSettings: () -> Unit,
    send: (PeerHandle, FixtureKind) -> Unit,
    arm: (PeerHandle?, LockMode) -> Unit,
    cancel: () -> Unit,
) {
    // The messenger scaffold around this screen already handles the system bars.
    Scaffold(contentWindowInsets = WindowInsets(0)) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Bluetooth Mesh Lab", style = MaterialTheme.typography.headlineMedium)
                    Text("Synthetic fixtures only · Security review pending", color = MaterialTheme.colorScheme.error)
                    if (state.active && state.mesh == null) Text("Insecure direct lab")
                    state.alias?.let { Text("Session $it", fontFamily = FontFamily.Monospace) }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.status, style = MaterialTheme.typography.titleMedium)
                        access.capabilities.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        if (state.active) {
                            Button(onClick = stop) { Text("Stop Bluetooth lab") }
                        } else if (access.blocker == null) {
                            Button(onClick = { start(true, false) }) { Text("Start encrypted mesh · Relay off") }
                            OutlinedButton(onClick = { start(true, true) }) { Text("Start encrypted mesh + relay") }
                            TextButton(onClick = { start(false, false) }) { Text("Enable insecure direct lab") }
                        } else {
                            Text(access.blocker)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = requestAccess) { Text("Resolve access") }
                                TextButton(onClick = openSettings) { Text("App settings") }
                            }
                        }
                    }
                }
            }
            if (state.active) {
                state.mesh?.let { mesh -> item { MeshPanel(mesh) } }
                item {
                    Text("Direct peers", style = MaterialTheme.typography.titleLarge)
                    if (state.peers.isEmpty()) Text("Waiting for a ready BLE connection")
                }
                items(state.peers.values.toList(), key = { it.peer.value }) { peer ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Peer ${peer.alias}", style = MaterialTheme.typography.titleMedium)
                            Text("${peer.role.name.lowercase()} · MTU ${peer.mtu} · chunk ${peer.chunk} · Ready")
                            if (state.mesh == null) for (kind in FixtureKind.entries) {
                                OutlinedButton(onClick = { send(peer.peer, kind) }) {
                                    Text("Send ${kind.label} · ${kind.size} B")
                                }
                            }
                            if (state.mesh == null && state.lockRun == null) {
                                for (mode in LockMode.entries) {
                                    TextButton(onClick = { arm(peer.peer, mode) }) { Text("Locked test · ${mode.label}") }
                                }
                            }
                        }
                    }
                }
                if (state.mesh == null) item {
                    if (state.lockRun != null) {
                        Text(state.lockRun)
                        TextButton(onClick = cancel) { Text("Cancel locked test") }
                    } else if (state.peers.isEmpty()) {
                        for (mode in LockMode.entries) {
                            OutlinedButton(onClick = { arm(null, mode) }) { Text("Next peer test · ${mode.label}") }
                        }
                    }
                    if (state.lockRun == null) {
                        Text(
                            "Natural sleep holds no wake lock, so slots can be late or missed while the phone sleeps. " +
                                "Wake-lock assisted keeps the CPU awake for this test, up to 12 minutes.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item {
                HorizontalDivider()
                Text("Session events", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                if (state.events.isEmpty()) Text("Link and fixture activity will appear here")
            }
            items(state.events) { event ->
                Text(event, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
