package org.offlinemesh.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.offlinemesh.core.Id
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Positions are for readability only. They say nothing about where a phone is. */
private fun positions(graph: Graph, width: Float, height: Float): Map<String, Offset> {
    val center = Offset(width / 2, height / 2)
    val radius = minOf(width, height) / 2f
    val result = mutableMapOf(SELF to center)
    for (distance in 1..2) {
        val ring = graph.nodes.filter { it.distance == distance }
        ring.forEachIndexed { index, node ->
            val angle = 2 * PI * index / ring.size - PI / 2 + if (distance == 2) PI / 6 else 0.0
            val r = radius * if (distance == 1) .48f else .86f
            result[node.key] = center + Offset((r * cos(angle)).toFloat(), (r * sin(angle)).toFloat())
        }
    }
    return result
}

@Composable
private fun NetworkMap(graph: Graph, selected: String?, active: Boolean, select: (String?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    fun color(evidence: Evidence) = when (evidence) {
        Evidence.OBSERVED -> colors.primary
        Evidence.REPORTED -> colors.tertiary
        Evidence.STALE -> colors.outline
    }
    Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large) {
        Canvas(Modifier.fillMaxWidth().height(300.dp).semantics {
            contentDescription = "Network map: this phone and ${graph.nodes.size} others. Listed below."
        }.pointerInput(graph) {
            detectTapGestures { tap ->
                val at = positions(graph, size.width.toFloat(), size.height.toFloat())
                select(graph.nodes.map { it.key }.minByOrNull { (at.getValue(it) - tap).getDistance() }
                    ?.takeIf { (at.getValue(it) - tap).getDistance() < 32.dp.toPx() })
            }
        }) {
            val at = positions(graph, size.width, size.height)
            for (edge in graph.edges) {
                val from = at[edge.from] ?: continue
                val to = at[edge.to] ?: continue
                drawLine(color(edge.evidence), from, to, 2.dp.toPx(),
                    pathEffect = if (edge.evidence == Evidence.OBSERVED) null
                    else PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            }
            for (node in graph.nodes) {
                val point = at.getValue(node.key)
                drawCircle(color(node.evidence).copy(alpha = .22f), 18.dp.toPx(), point)
                drawCircle(color(node.evidence), 8.dp.toPx(), point)
                if (node.relay) drawCircle(colors.secondary, 13.dp.toPx(), point, style = Stroke(2.dp.toPx()))
                if (node.key == selected) drawCircle(colors.onSurface, 20.dp.toPx(), point, style = Stroke(2.dp.toPx()))
            }
            val me = if (active) colors.primary else colors.outline
            drawCircle(me.copy(alpha = .22f), 24.dp.toPx(), at.getValue(SELF))
            drawCircle(me, 11.dp.toPx(), at.getValue(SELF))
        }
    }
}

@Composable
internal fun MeshScreen(ui: Ui, controls: MeshControls, relayPreference: Boolean) {
    val view = ui.view
    val lab = ui.lab
    val running = lab.mesh != null
    val network = view?.network ?: NetworkState()
    val graph = remember(view?.links, network) {
        if (!running) Graph(emptyList(), emptyList())
        else buildGraph(view?.links.orEmpty(), network.lost, network.reporters, network.ownAlias, network.observedAt)
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val traces = view?.traces.orEmpty().values.sortedByDescending { it.events.last().at }.take(12)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { NetworkMap(graph, selected, running) { selected = it } }
        item {
            Text("Solid: observed by this phone · dashed amber: reported by another · grey: stale · violet ring: relaying",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val direct = view?.links?.size ?: 0
            Text(when {
                !running -> "Mesh is off"
                direct == 0 -> "Looking for nearby devices…"
                direct == 1 -> "1 device linked"
                else -> "$direct devices linked"
            }, style = MaterialTheme.typography.titleLarge)
            Text("${view?.pending ?: 0} of my messages pending · ${network.relayStored} held for others · " +
                "${network.forwarded} relay hand-offs this session", style = MaterialTheme.typography.bodyMedium)
            val self = view?.self?.id
            if (running && self != null) Text("This phone appears to others as ${linkTag(self)}",
                style = MaterialTheme.typography.bodySmall)
        }
        items(graph.nodes, key = { it.key }) { node ->
            Card(Modifier.fillMaxWidth().clickable { selected = node.key.takeIf { it != selected } }) {
                Column(Modifier.padding(14.dp)) {
                    Text(node.title, style = MaterialTheme.typography.titleMedium)
                    Text("${node.evidence.name.lowercase().replaceFirstChar(Char::uppercase)} · " +
                        "estimated ${node.distance} link(s) away" + if (node.relay) " · relaying" else "",
                        style = MaterialTheme.typography.labelMedium)
                    if (selected == node.key) node.details.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (traces.isNotEmpty()) item { SectionTitle("Recent route events") }
        items(traces, key = { "t" + stableItemKey(it.message) }) { trace ->
            Card(Modifier.fillMaxWidth().clickable { ui.nav.push("info/${stableItemKey(trace.message)}") }) {
                Column(Modifier.padding(14.dp)) {
                    Text("${if (trace.receipt) "Receipt" else "Message"} ${trace.reference}",
                        style = MaterialTheme.typography.titleSmall)
                    val last = trace.events.last()
                    Text("${time(last.at)} · ${last.step.name.lowercase().replace('_', ' ')} · link ${last.link}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            when {
                running -> Button(controls.stop) { Text("Stop mesh") }
                lab.active -> Text("Insecure direct lab is active. Stop it in Diagnostics first.")
                controls.access.blocker != null -> {
                    Text(controls.access.blocker)
                    Button(controls.requestAccess) { Text("Resolve access") }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ controls.start(true, relayPreference) }) {
                        Text(if (relayPreference) "Start mesh with relay" else "Start mesh")
                    }
                    if (!relayPreference) OutlinedButton({ controls.start(true, true) }) { Text("Start with relay") }
                }
            }
        }
    }
}

/** Route inspector for one message, or for an envelope this phone only carried. */
@Composable
internal fun MessageInfoScreen(ui: Ui, id: Id) {
    val view = ui.view ?: return
    val item = view.messages.firstOrNull { it.id == id }
    val trace = view.traces[id]
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Reference ${id.tag()}", style = MaterialTheme.typography.titleLarge)
        Text("The same reference appears on every phone that handles this envelope.",
            style = MaterialTheme.typography.bodySmall)
        if (item != null) {
            Text("Created ${time(item.created)} on the sender's clock")
            Text("Status: ${item.state}")
            val peer = view.person(item.contact)?.display ?: "Contact ${Names.short(item.contact)}"
            val route = describeRoute(trace, item.outgoing, item.state == "Delivered", peer)
            SectionTitle("Route")
            Text(route.path, style = MaterialTheme.typography.titleMedium)
            Text(route.summary)
            trace?.events?.firstOrNull { it.step == Step.SENT_DIRECT || it.step == Step.OFFERED_RELAY }?.let {
                Text("First send attempt ${time(it.at)}")
            }
        }
        SectionTitle("Events recorded on this phone")
        val lines = describeRoute(trace, item?.outgoing ?: true, item?.state == "Delivered", "recipient").lines
        if (lines.isEmpty()) Text("None recorded")
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text("Link names are pseudonyms claimed by nearby phones. Link counts travel unauthenticated, so they " +
            "are not proof of a physical path.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
