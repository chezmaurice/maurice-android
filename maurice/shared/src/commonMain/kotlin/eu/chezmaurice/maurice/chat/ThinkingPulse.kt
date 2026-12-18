package eu.chezmaurice.maurice.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.chezmaurice.ui.LocalMauriceTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The one progress mark of a turn — `ThinkingPulse.swift`: a dot breathing, with a ring that
 * ripples out of it and fades, in a box of 1.5 × [size] by [size]. (Four candidates were tried
 * from Settings; this one was kept.)
 */
@Composable
fun ThinkingPulse(
    color: Color = LocalMauriceTheme.current.inkSoft,
    size: Dp = 16.dp,
    modifier: Modifier = Modifier,
) {
    val side = size // DrawScope has a `size` of its own
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now -> t = (now - start) / 1e9f }
    }
    Canvas(modifier.size(width = side * 1.5f, height = side)) {
        val s = side.toPx()
        // A 1.6 s cycle: the ring leaves the dot at 0 and is gone by 1.
        val phase = (t / 1.6f) % 1f
        val breath = 0.85f + 0.15f * sin(t * 2 * PI.toFloat() / 1.6f)
        val line = 1.2f * density
        val ring = s * (0.35f + 0.65f * phase) / 2
        drawCircle(color.copy(alpha = 0.7f * (1 - phase)), radius = max(0f, ring - line / 2), center = center, style = Stroke(line))
        drawCircle(color, radius = s * 0.38f * breath / 2, center = center)
    }
}
