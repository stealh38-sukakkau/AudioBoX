package com.audiobox.player.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun SongProgressBar(
    currentPositionMs: Long, durationMs: Long, onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier, accent: Color = Color.White
) {
    var dragging by remember(durationMs) { mutableStateOf(false) }
    var dragProgress by remember(durationMs) { mutableFloatStateOf(0f) }
    var pending by remember(durationMs) { mutableStateOf<Float?>(null) }
    val actual = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val progress = if (dragging) dragProgress else pending ?: actual
    val seek by rememberUpdatedState(onSeek)
    val enabled = durationMs > 0
    val height by animateDpAsState(if (dragging) 12.dp else 7.dp,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), label = "bar height")
    val lift by animateFloatAsState(if (dragging) 1f else 0f, label = "press")
    LaunchedEffect(pending) {
        if (pending != null) { delay(1200); pending = null }
    }
    LaunchedEffect(actual, pending) {
        if (pending?.let { abs(actual - it) < .015f } == true) pending = null
    }
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(36.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress { if (enabled) { seek(it.coerceIn(0f, 1f)); true } else false }
            }
            .pointerInput(enabled, durationMs) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun fraction(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    dragging = true
                    dragProgress = fraction(down.position.x)
                    down.consume()
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            dragProgress = fraction(change.position.x)
                            change.consume()
                        } while (change.pressed)
                        pending = dragProgress
                        seek(dragProgress)
                    } finally { dragging = false }
                }
            }) {
            val h = height.toPx()
            val y = (size.height - h) / 2
            val radius = CornerRadius(h / 2)
            drawRoundRect(Color.White.copy(alpha = .24f), Offset(0f, y), Size(size.width, h), radius)
            val width = size.width * progress
            if (width > 0f) drawRoundRect(
                androidx.compose.ui.graphics.lerp(accent, Color.White, .65f + .35f * lift),
                Offset(0f, y), Size(width, h), CornerRadius(minOf(width / 2, h / 2))
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = (1 + 2 * lift).dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            val position = if (dragging || pending != null) (progress * durationMs).toLong() else currentPositionMs
            val color = Color.White.copy(alpha = .64f - .12f * lift)
            Text(formatDuration(position), style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Medium, letterSpacing = .3.sp)
            Text(if (durationMs > 0) "-${formatDuration((durationMs - position).coerceAtLeast(0))}" else "--:--",
                style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Medium, letterSpacing = .3.sp)
        }
    }
}

fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
}
