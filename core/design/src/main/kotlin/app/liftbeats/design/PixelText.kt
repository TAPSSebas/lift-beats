package app.liftbeats.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A 5 by 7 pixel alphabet. Each row is five bits, left to right. */
internal object PixelFont {
    const val ROWS = 7
    const val COLUMNS = 5
    private val glyphs: Map<Char, IntArray> = listOf(
        "A" to "14 17 17 31 17 17 17", "B" to "30 17 17 30 17 17 30", "C" to "14 17 16 16 16 17 14", "D" to "30 17 17 17 17 17 30",
        "E" to "31 16 16 30 16 16 31", "F" to "31 16 16 30 16 16 16", "G" to "14 17 16 23 17 17 15", "H" to "17 17 17 31 17 17 17",
        "I" to "14 4 4 4 4 4 14", "J" to "7 2 2 2 2 18 12", "K" to "17 18 20 24 20 18 17", "L" to "16 16 16 16 16 16 31",
        "M" to "17 27 21 21 17 17 17", "N" to "17 17 25 21 19 17 17", "O" to "14 17 17 17 17 17 14", "P" to "30 17 17 30 16 16 16",
        "Q" to "14 17 17 17 21 18 13", "R" to "30 17 17 30 20 18 17", "S" to "15 16 16 14 1 1 30", "T" to "31 4 4 4 4 4 4",
        "U" to "17 17 17 17 17 17 14", "V" to "17 17 17 17 17 10 4", "W" to "17 17 17 21 21 21 10", "X" to "17 17 10 4 10 17 17",
        "Y" to "17 17 17 10 4 4 4", "Z" to "31 1 2 4 8 16 31", "0" to "14 17 19 21 25 17 14", "1" to "4 12 4 4 4 4 14",
        "2" to "14 17 1 2 4 8 31", "3" to "31 2 4 2 1 17 14", "4" to "2 6 10 18 31 2 2", "5" to "31 16 30 1 1 17 14",
        "6" to "6 8 16 30 17 17 14", "7" to "31 1 2 4 8 8 8", "8" to "14 17 17 14 17 17 14", "9" to "14 17 17 15 1 2 12",
        " " to "0 0 0 0 0 0 0", ":" to "0 4 4 0 4 4 0", "-" to "0 0 0 31 0 0 0", "." to "0 0 0 0 0 12 12",
    ).associate { (c, rows) -> c[0] to rows.split(" ").map(String::toInt).toIntArray() }

    val supported get() = glyphs.keys
    fun rows(c: Char): IntArray = glyphs[c.uppercaseChar()] ?: glyphs.getValue('-')
}

/** Large title text drawn as pixels. Screen readers get the plain words. */
@Composable
fun PixelText(text: String, modifier: Modifier = Modifier, pixel: Dp = 4.dp, color: Color = MaterialTheme.colorScheme.primary) {
    val columns = text.length * (PixelFont.COLUMNS + 1) - 1
    Canvas(modifier.size(pixel * columns, pixel * PixelFont.ROWS).semantics { contentDescription = text; heading() }) {
        val step = pixel.toPx()
        text.forEachIndexed { i, c ->
            PixelFont.rows(c).forEachIndexed { y, bits ->
                for (x in 0 until PixelFont.COLUMNS) if ((bits shr (PixelFont.COLUMNS - 1 - x)) and 1 == 1) {
                    // Slightly too large, so that no gaps show between pixels.
                    drawRect(color, Offset((i * (PixelFont.COLUMNS + 1) + x) * step, y * step), Size(step * 1.02f, step * 1.02f))
                }
            }
        }
    }
}
