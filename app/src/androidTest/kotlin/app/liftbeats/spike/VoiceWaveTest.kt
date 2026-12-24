package app.liftbeats.spike

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.LiftTheme
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.music.Library
import app.liftbeats.music.MusicActions
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsState
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Draws the whole app with a pretend friend, because one phone alone cannot receive a voice. */
class VoiceWaveTest {
    @get:Rule val rule = createComposeRule()
    private var talking by mutableStateOf(false)
    private var active by mutableStateOf(true)
    @Volatile private var level = 0f

    private inline fun <reified T> noActions() =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
            when (method.name) { "equals" -> self === args[0]; "hashCode" -> 0; else -> null }
        } as T

    private fun bar() = rule.onNode(hasContentDescription("A friend is talking") or hasContentDescription("Nobody is talking"))
    private fun picture() = bar().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    /** How many rows of pixels the drawing covers. */
    private fun Bitmap.drawnRows(): Int {
        val background = getPixel(0, 0)
        return (0 until height).count { y -> (0 until width).any { x -> getPixel(x, y) != background } }
    }

    @Test fun wavesFollowTheVoice() {
        rule.mainClock.autoAdvance = false // The waves never stand still, so the test moves time itself.
        rule.setContent {
            LiftTheme(ThemeMode.DARK, Palette.VOLT) {
                LiftApp(
                    Library.SAMPLE, null, ConnectState("Me", "Room open", active = active, friendTalking = talking),
                    SettingsState(ThemeMode.DARK, Palette.VOLT, MicChoice.EARBUDS, 0, LoudnessSettings(), DuckSettings(), null, true, false, "", emptyList()),
                    { level }, noActions<MusicActions>(), noActions<ConnectActions>(), noActions<SettingsActions>(), null, {}, false, {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(500)
        val calm = picture()

        level = 0.35f; talking = true; rule.mainClock.advanceTimeBy(800)
        val soft = picture()
        level = 0.95f; rule.mainClock.advanceTimeBy(800)
        val loud = picture()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        File(dir, "wave.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.mainClock.advanceTimeBy(200)
        val later = picture()
        assertTrue("${calm.drawnRows()} ${soft.drawnRows()} ${loud.drawnRows()}", calm.drawnRows() * 2 < soft.drawnRows() && soft.drawnRows() * 3 / 2 < loud.drawnRows())
        assertFalse("The waves should move", loud.sameAs(later))

        talking = false; rule.mainClock.advanceTimeBy(2_500)
        assertTrue("Back to the calm line", calm.sameAs(picture()))

        active = false; rule.mainClock.advanceTimeBy(500)
        bar().assertDoesNotExist()
    }
}
