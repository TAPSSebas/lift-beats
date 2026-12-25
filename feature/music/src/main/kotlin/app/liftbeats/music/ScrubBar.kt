package app.liftbeats.music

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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.liftbeats.library.clock
import kotlin.math.abs

/** Measures how loud each part of a song is. The app supplies it, so that screens do no file work. */
val LocalWaveform = staticCompositionLocalOf<suspend (songId: String) -> FloatArray?> { { null } }

/** Dragging further away from the bar moves through the song more slowly, for finding an exact moment. */
internal fun scrubSpeed(distance: Float, height: Float) = when {
    distance < height -> 1f
    distance < height * 2.5f -> 0.35f
    else -> 0.1f
}

/** The song as bars: high is loud. Tap or drag anywhere to jump there. */
@Composable
fun ScrubBar(songId: String?, position: Long, duration: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val load = LocalWaveform.current
    val wave by produceState<FloatArray?>(null, songId) { value = null; if (songId != null) value = load(songId) }
    var drag by remember(songId) { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    val seek by rememberUpdatedState(onSeek)
    val haptic = LocalHapticFeedback.current
    val played = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.outlineVariant
    val at = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = (at * duration).toLong()
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(72.dp).semantics {
                contentDescription = "Position in the song"
                stateDescription = "${clock(shown)} of ${clock(duration)}"
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress { seek((it.coerceIn(0f, 1f) * duration).toLong()); true }
            }.pointerInput(songId, duration > 0) {
                if (duration <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume() // So that the page does not scroll along.
                    var spot = (down.position.x / size.width).coerceIn(0f, 1f)
                    drag = spot
                    var finished = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) { finished = true; break }
                        val outside = abs(change.position.y - size.height / 2f) - size.height / 2f
                        val now = scrubSpeed(outside, size.height.toFloat())
                        if (now != speed) { speed = now; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                        spot = (spot + change.positionChange().x / size.width * now).coerceIn(0f, 1f)
                        drag = spot
                        change.consume()
                    }
                    if (finished) seek((spot * duration).toLong())
                    drag = null
                    speed = 1f
                }
            },
        ) {
            val bars = wave
            val n = bars?.size ?: 60
            val step = size.width / n
            val wide = step * 0.62f
            for (i in 0 until n) {
                val h = (size.height * (if (bars == null) 0.12f else 0.08f + 0.92f * bars[i])).coerceAtLeast(wide)
                drawRoundRect(if ((i + 0.5f) / n <= at) played else rest, Offset(i * step, (size.height - h) / 2), Size(wide, h), CornerRadius(wide / 2))
            }
            if (duration > 0) drawRoundRect(played, Offset((at * size.width - 1.dp.toPx()).coerceIn(0f, size.width - 2.dp.toPx()), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(clock(shown), style = if (drag != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
            Text(
                if (drag == null) "" else if (speed == 1f) "Move away for finer control" else if (speed > 0.2f) "Slow" else "Very slow",
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(clock(duration), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
