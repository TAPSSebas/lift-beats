package app.liftbeats.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class DesignTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun `text is readable in every preset and theme`() {
        for (p in Palette.entries) for (dark in listOf(true, false)) with(p.scheme(dark)) {
            for ((name, pair) in mapOf(
                "text" to (onBackground to background), "text on panel" to (onSurface to surfaceVariant),
                "quiet text" to (onSurfaceVariant to background), "quiet text on panel" to (onSurfaceVariant to surfaceVariant),
                "button" to (onPrimary to primary), "accent" to (primary to background), "accent on panel" to (primary to surfaceVariant),
                "live" to (onError to error), "warning on panel" to (error to surfaceVariant), "warning" to (error to background),
            )) assertTrue("$p dark=$dark $name ${contrast(pair.first, pair.second)}", contrast(pair.first, pair.second) >= 4.5f)
        }
    }

    @Test fun `every letter and digit fits the pixel grid`() {
        val needed = ('A'..'Z') + ('0'..'9') + ' ' + ':'
        assertTrue(PixelFont.supported.containsAll(needed))
        for (c in PixelFont.supported) { assertEquals("$c", 7, PixelFont.rows(c).size); assertTrue("$c", PixelFont.rows(c).all { it in 0..31 }) }
    }

    @Test fun `unknown saved choices fall back`() {
        assertEquals(Palette.MONO, Palette.named("gone")); assertEquals(ThemeMode.DARK, ThemeMode.named(null)); assertEquals(AppStyle.SMOOTH, AppStyle.named("gone"))
    }
}
