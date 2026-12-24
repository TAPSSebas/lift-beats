package app.liftbeats.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import java.util.Random

/** Stand-in cover art in the current style. The same [seed] always gives the same picture. */
@Composable
fun CoverArt(seed: String, modifier: Modifier = Modifier) {
    val style = LocalAppStyle.current
    // Enough random numbers for every style, drawn once.
    val r = remember(seed) { Random(seed.hashCode().toLong()).let { random -> FloatArray(64) { random.nextFloat() } } }
    val on = MaterialTheme.colorScheme.primary
    val panel = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.aspectRatio(1f).background(panel).clipToBounds()) {
        when (style) {
            AppStyle.DOTS -> dots(r, on)
            AppStyle.SMOOTH -> bubbles(r, on)
            AppStyle.STUDIO -> vinyl(r, on, panel)
            AppStyle.TERMINAL -> bars(r, on)
            AppStyle.ARCADE -> alien(r, on, panel)
        }
    }
}

private const val GRID = 9

private fun DrawScope.dots(r: FloatArray, on: Color) {
    val step = size.width / (GRID + 2)
    for (y in 0 until GRID) for (x in 0 until GRID) {
        val v = r[y * 5 + minOf(x, GRID - 1 - x)]
        val lit = v < 0.62f
        drawCircle(on, step * if (lit) 0.16f + v * 0.48f else 0.06f, Offset((x + 1.5f) * step, (y + 1.5f) * step), if (lit) 1f else 0.35f)
    }
}

private fun DrawScope.bubbles(r: FloatArray, on: Color) = repeat(4) {
    val radius = size.width * (0.22f + 0.26f * r[it * 3])
    drawCircle(on, radius, Offset(size.width * r[it * 3 + 1], size.height * r[it * 3 + 2]), alpha = 0.3f + 0.15f * it)
}

private fun DrawScope.vinyl(r: FloatArray, on: Color, panel: Color) {
    val radius = size.width * 0.44f
    drawCircle(on, radius)
    repeat(5) { drawCircle(panel, radius * (0.5f + 0.08f * it + 0.05f * r[it]), style = Stroke(size.width * 0.008f)) }
    val box = Size(radius * 2, radius * 2)
    val corner = Offset(center.x - radius, center.y - radius)
    // Light on the grooves, from a different side for every record.
    for (turn in listOf(0f, 180f)) drawArc(panel, r[7] * 180 + turn, 24f + 30f * r[8], true, corner, box, alpha = 0.45f)
    val label = radius * (0.26f + 0.24f * r[6])
    drawCircle(panel, label)
    if (r[9] < 0.5f) drawArc(on, r[10] * 360, 180f, true, Offset(center.x - label * 0.8f, center.y - label * 0.8f), Size(label * 1.6f, label * 1.6f), alpha = 0.6f)
    drawCircle(on, radius * 0.07f)
}

private fun DrawScope.bars(r: FloatArray, on: Color) {
    val step = size.height / 9
    for (y in 0 until 7) {
        val length = 0.2f + 0.6f * r[y]
        drawRect(on, Offset(size.width * 0.1f, (y + 1.2f) * step), Size(size.width * length, step * 0.6f), alpha = if (r[y + 8] < 0.4f) 0.45f else 1f)
    }
}

/** A mirrored 8 by 8 figure that always has a body, two eyes and some legs. */
private fun DrawScope.alien(r: FloatArray, on: Color, panel: Color) {
    val step = size.width / 10
    fun pixel(x: Int, y: Int, color: Color) = drawRect(color, Offset((x + 1) * step, (y + 1) * step), Size(step * 1.02f, step * 1.02f))
    for (y in 0 until 8) for (x in 0 until 4) {
        val chance = when {
            y in 2..4 && x >= 1 -> 1f
            y == 5 && x >= 2 -> 1f
            x == 0 -> 0.45f
            y >= 6 -> 0.5f
            else -> 0.65f
        }
        if (r[y * 4 + x] < chance) { pixel(x, y, on); pixel(7 - x, y, on) }
    }
    pixel(2, 3, panel); pixel(5, 3, panel)
}
