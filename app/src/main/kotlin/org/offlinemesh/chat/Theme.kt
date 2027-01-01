package org.offlinemesh.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Dark "signal" look: deep navy, one cyan accent, violet for relays, amber for waiting. */
internal object MeshColors {
    val success = Color(0xFF38D9A9)
    val warning = Color(0xFFF4B860)
}

private val Night = darkColorScheme(
    primary = Color(0xFF36D9F5), onPrimary = Color(0xFF00232C),
    primaryContainer = Color(0xFF124456), onPrimaryContainer = Color(0xFFD5F9FF),
    secondary = Color(0xFFB69CFF), onSecondary = Color(0xFF1D0F4A),
    secondaryContainer = Color(0xFF17424D), onSecondaryContainer = Color(0xFFD5FFFC),
    tertiary = Color(0xFFF4B860), error = Color(0xFFF87171),
    background = Color(0xFF0B1424), onBackground = Color(0xFFEAF4FF),
    surface = Color(0xFF0B1424), onSurface = Color(0xFFEAF4FF),
    surfaceVariant = Color(0xFF142237), onSurfaceVariant = Color(0xFF92A9BA),
    surfaceContainer = Color(0xFF142237), surfaceContainerHigh = Color(0xFF1B304B),
    surfaceContainerHighest = Color(0xFF213A58), surfaceContainerLow = Color(0xFF101D30),
    outline = Color(0xFF35507A), outlineVariant = Color(0xFF1E2E4D),
)

private val Day = lightColorScheme(
    primary = Color(0xFF00696E), onPrimary = Color.White,
    primaryContainer = Color(0xFFC3F1F0), onPrimaryContainer = Color(0xFF002022),
    secondary = Color(0xFF5B45A8), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEDEC), onSecondaryContainer = Color(0xFF002022),
    tertiary = Color(0xFF8A5300), error = Color(0xFFB3204B),
    background = Color(0xFFF2F6FB), onBackground = Color(0xFF0C1626),
    surface = Color(0xFFF2F6FB), onSurface = Color(0xFF0C1626),
    surfaceVariant = Color(0xFFE2EAF5), onSurfaceVariant = Color(0xFF43536D),
    surfaceContainer = Color(0xFFE9F0F9), surfaceContainerHigh = Color(0xFFE2EAF5),
    surfaceContainerHighest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF),
    outline = Color(0xFF6F83A3), outlineVariant = Color(0xFFC6D3E6),
)

@Composable
internal fun MeshTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Night else Day,
        typography = Typography(), shapes = Shapes(
            small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
        ), content = content)
