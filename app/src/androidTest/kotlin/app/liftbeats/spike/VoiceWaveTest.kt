package app.liftbeats.spike

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VoiceWaveTest {
    @get:Rule val rule = createComposeRule()
    private var style by mutableStateOf(AppStyle.SMOOTH)
    private var talking by mutableStateOf(false)
    private var active by mutableStateOf(true)
    @Volatile private var level = 0f

    private fun bar() = rule.onNode(hasContentDescription("A friend is talking") or hasContentDescription("Nobody is talking"))
    private fun picture() = bar().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    /** How many rows of pixels the drawing covers. */
    private fun Bitmap.drawnRows(): Int {
        val background = getPixel(0, 0)
        return (0 until height).count { y -> (0 until width).any { x -> getPixel(x, y) != background } }
    }

    @Test fun wavesFollowTheVoiceInEveryStyle() {
        rule.mainClock.autoAdvance = false // The waves never stand still, so the test moves time itself.
        rule.setContent {
            PretendApp(ThemeMode.DARK, Palette.VOLT, style, ConnectState("Me", "Room open", active = active, friendTalking = talking), level = { level })
        }
        for (s in AppStyle.entries) {
            style = s; rule.mainClock.advanceTimeBy(500)
            val calm = picture()
            level = 0.35f; talking = true; rule.mainClock.advanceTimeBy(800)
            val soft = picture()
            level = 0.95f; rule.mainClock.advanceTimeBy(800)
            val loud = picture()
            rule.onRoot().captureToImage().asAndroidBitmap().saveAs("wave-$s")
            rule.mainClock.advanceTimeBy(200)
            val later = picture()
            assertTrue("$s ${calm.drawnRows()} ${soft.drawnRows()} ${loud.drawnRows()}", calm.drawnRows() < soft.drawnRows() && soft.drawnRows() * 4 / 3 < loud.drawnRows())
            assertFalse("$s waves should move", loud.sameAs(later))
            talking = false; rule.mainClock.advanceTimeBy(2_500)
            assertTrue("$s back to calm", calm.sameAs(picture()))
        }
        active = false; rule.mainClock.advanceTimeBy(500)
        bar().assertDoesNotExist()
    }
}
