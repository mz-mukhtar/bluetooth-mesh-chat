package org.offlinemesh.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Tab icons drawn here so the app needs no icon library. */
@Composable
internal fun TabIcon(name: String) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        val line = Stroke(1.8f * u, cap = StrokeCap.Round)
        fun at(x: Float, y: Float) = Offset(x * u, y * u)
        fun link(a: Offset, b: Offset) = drawLine(color, a, b, line.width, StrokeCap.Round)
        when (name) {
            "Chats" -> {
                drawRoundRect(color, at(3f, 4f), Size(18 * u, 13 * u),
                    androidx.compose.ui.geometry.CornerRadius(4 * u), style = line)
                link(at(8f, 17f), at(6f, 21f)); link(at(8f, 9f), at(16f, 9f)); link(at(8f, 13f), at(13f, 13f))
            }
            "Mesh" -> {
                val nodes = listOf(at(12f, 4f), at(4f, 18f), at(20f, 18f), at(12f, 13f))
                for (node in nodes.take(3)) link(nodes[3], node)
                link(nodes[0], nodes[1]); link(nodes[0], nodes[2])
                for (node in nodes) drawCircle(color, 2.6f * u, node)
            }
            "Contacts" -> {
                drawCircle(color, 4 * u, at(12f, 8f), style = line)
                drawArc(color, 180f, 180f, false, at(4f, 14f), Size(16 * u, 14 * u), style = line)
            }
            else -> for ((y, knob) in listOf(6f to 15f, 12f to 8f, 18f to 13f)) {
                link(at(4f, y), at(20f, y)); drawCircle(color, 2.8f * u, at(knob, y))
            }
        }
    }
}

/** Six-sided badge coloured from the identity, so different keys look different. */
@Composable
internal fun Avatar(name: String, seed: Int, size: Int = 44) {
    val colors = listOf(Color(0xFF4DE8E0), Color(0xFFB69CFF), Color(0xFFFFC46B), Color(0xFF7BE58A), Color(0xFFFF8FB1))
    val color = colors[Math.floorMod(seed, colors.size)]
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val hex = androidx.compose.ui.graphics.Path()
            for (i in 0 until 6) {
                val angle = PI / 3 * i - PI / 2
                val x = center.x + this.size.width / 2.1f * cos(angle).toFloat()
                val y = center.y + this.size.height / 2.1f * sin(angle).toFloat()
                if (i == 0) hex.moveTo(x, y) else hex.lineTo(x, y)
            }
            hex.close()
            drawPath(hex, color.copy(alpha = .18f))
            drawPath(hex, color, style = Stroke(2.dp.toPx()))
        }
        // The first code point, so a name starting with a supplementary character stays whole.
        val initial = if (name.isEmpty()) "" else String(Character.toChars(name.codePointAt(0)))
        Text(initial.uppercase(), style = MaterialTheme.typography.titleMedium)
    }
}

internal data class MapNode(val label: String, val relay: Boolean, val saved: Boolean)

/** This device in the middle, one spoke per linked peer. The pulse runs briefly after a change. */
@Composable
internal fun MeshMap(nodes: List<MapNode>, active: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val pulse = remember { Animatable(1f) }
    // Finite on purpose: a radar that never stops costs battery.
    LaunchedEffect(nodes, active) {
        if (active) repeat(3) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween(1400, easing = LinearEasing))
        }
    }
    Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = modifier) {
        Canvas(Modifier.fillMaxWidth().height(260.dp).semantics {
            contentDescription = "Mesh map: ${nodes.size} linked devices"
        }) {
            val radius = size.minDimension / 2.4f
            val grid = 32.dp.toPx()
            var x = center.x % grid
            while (x < size.width) {
                drawLine(colors.outlineVariant.copy(alpha = .35f), Offset(x, 0f), Offset(x, size.height)); x += grid
            }
            var y = center.y % grid
            while (y < size.height) {
                drawLine(colors.outlineVariant.copy(alpha = .35f), Offset(0f, y), Offset(size.width, y)); y += grid
            }
            for (step in 1..3) drawCircle(colors.outline.copy(alpha = .45f), radius * step / 3, style = Stroke(1.dp.toPx()))
            if (active && pulse.value < 1f) {
                drawCircle(colors.primary.copy(alpha = 1f - pulse.value), radius * 1.15f * pulse.value,
                    style = Stroke(2.dp.toPx()))
            }
            nodes.forEachIndexed { index, node ->
                val angle = 2 * PI * index / nodes.size - PI / 5
                val end = center + Offset((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat())
                val color = if (node.saved) colors.primary else colors.tertiary
                drawLine(color.copy(alpha = .8f), center, end, 2.dp.toPx(),
                    pathEffect = if (node.saved) null else PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                drawCircle(color.copy(alpha = .22f), 18.dp.toPx(), end)
                drawCircle(color, 8.dp.toPx(), end)
                if (node.relay) drawCircle(colors.secondary, 14.dp.toPx(), end, style = Stroke(2.dp.toPx()))
            }
            val me = if (active) colors.primary else colors.outline
            drawCircle(me.copy(alpha = .22f), 24.dp.toPx())
            drawCircle(me, 11.dp.toPx())
        }
    }
}
