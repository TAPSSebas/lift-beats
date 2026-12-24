package app.liftbeats.design

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** One flowing line: how tall, how many waves across, how fast and which way it moves, how visible. */
private class Strand(val height: Float, val waves: Float, val speed: Float, val alpha: Float, val width: Float)

private val STRANDS = listOf(
    Strand(0.45f, 2.6f, -1.3f, 0.30f, 1.5f),
    Strand(0.70f, 1.7f, 0.8f, 0.50f, 2f),
    Strand(1.00f, 2.1f, 1.0f, 1.00f, 2.5f),
)

/**
 * Flowing waves that follow a friend's voice. [level] (0 to 1) is read on every frame while [talking].
 * When it goes quiet the waves settle into a line, and then nothing is redrawn, to save battery.
 */
@Composable
fun VoiceWave(talking: Boolean, level: () -> Float, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(level)
    var height by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(talking) {
        // With animations switched off in Android, the height still shows the voice but nothing flows.
        val flows = ValueAnimator.areAnimatorsEnabled()
        var last = withFrameNanos { it }
        while (talking || height > 0.01f) withFrameNanos { now ->
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            val target = if (talking) latest().coerceIn(0f, 1f) else 0f
            height += (target - height) * (1 - exp(-dt / if (target > height) RISE else FALL))
            if (flows) phase = (phase + dt * (3f + 6f * height)) % PHASE_LOOP
        }
        height = 0f
    }
    val color = MaterialTheme.colorScheme.primary
    val path = remember { Path() }
    val style = LocalAppStyle.current
    Canvas(modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = if (talking) "A friend is talking" else "Nobody is talking" }) {
        when (style) {
            AppStyle.DOTS -> return@Canvas cells(color, height, phase, 6.dp.toPx(), round = true)
            AppStyle.ARCADE -> return@Canvas cells(color, height, phase, 8.dp.toPx(), round = false)
            AppStyle.STUDIO -> return@Canvas bars(color, height, phase, 6.dp.toPx(), 2.dp.toPx())
            AppStyle.TERMINAL -> return@Canvas bars(color, height, phase, 10.dp.toPx(), 7.dp.toPx())
            AppStyle.SMOOTH -> Unit
        }
        val middle = size.height / 2
        val step = 3.dp.toPx()
        STRANDS.forEach { s ->
            if (height == 0f && s.alpha < 1f) return@forEach // Quiet: a single calm line.
            path.reset()
            var x = 0f
            path.moveTo(0f, middle)
            while (x < size.width) {
                x = minOf(x + step, size.width)
                val at = x / size.width
                val edges = sin(PI.toFloat() * at).pow(2) // Tapers to nothing at both sides.
                val y = sin(2 * PI.toFloat() * s.waves * at - phase * s.speed) * edges * s.height * height * (middle - s.width.dp.toPx())
                path.lineTo(x, middle + y)
            }
            val visible = if (s.alpha < 1f) s.alpha else 0.45f + 0.55f * minOf(1f, height * 4)
            drawPath(path, color, visible, Stroke(s.width.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** How far the sound reaches at [at] (0 to 1 across the bar), from 0 to 1. */
private fun reach(at: Float, height: Float, phase: Float): Float {
    val turn = 2 * PI.toFloat()
    val mix = 0.6f * sin(turn * 2.1f * at - phase) + 0.4f * sin(turn * 3.7f * at + phase * 1.3f)
    return sin(PI.toFloat() * at) * height * (0.35f + 0.65f * abs(mix))
}

/** A grid of dots or blocks that lights up from the middle row. */
private fun DrawScope.cells(color: Color, height: Float, phase: Float, step: Float, round: Boolean) {
    val columns = (size.width / step).toInt()
    val half = ((size.height / step).toInt() - 1) / 2
    val left = (size.width - columns * step) / 2
    for (c in 0 until columns) {
        val lit = (reach((c + 0.5f) / columns, height, phase) * half * 1.3f).roundToInt().coerceAtMost(half)
        for (row in -lit..lit) {
            val center = Offset(left + (c + 0.5f) * step, size.height / 2 + row * step)
            val alpha = if (lit == 0) 0.45f else 1f
            if (round) drawCircle(color, step * 0.32f, center, alpha)
            else drawRect(color, center - Offset(step * 0.4f, step * 0.4f), Size(step * 0.8f, step * 0.8f), alpha)
        }
    }
}

private fun DrawScope.bars(color: Color, height: Float, phase: Float, step: Float, width: Float) {
    val columns = (size.width / step).toInt()
    val left = (size.width - columns * step) / 2
    for (c in 0 until columns) {
        val r = reach((c + 0.5f) / columns, height, phase)
        val h = maxOf(2.dp.toPx(), r * size.height)
        drawRect(color, Offset(left + c * step + (step - width) / 2, (size.height - h) / 2), Size(width, h), 0.45f + 0.55f * minOf(1f, r * 4))
    }
}

private const val RISE = 0.05f
private const val FALL = 0.18f
/** All strand speeds are multiples of 0.1, so every strand is back where it began here and never jumps. */
private const val PHASE_LOOP = (20 * PI).toFloat()
