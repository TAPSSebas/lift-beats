package app.liftbeats.spike

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.*
import app.liftbeats.settings.*
import app.liftbeats.voice.Talk
import org.junit.*

class StatsScreenTest {
    @get:Rule val rule = createComposeRule()
    private var stats by mutableStateOf(Stats()); private var style by mutableStateOf(AppStyle.SMOOTH); private var palette by mutableStateOf(Palette.VOLT)
    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs(name) }

    @Test fun statsShowAndADayCanBePicked() {
        rule.setContent { PretendApp(ThemeMode.DARK, palette, style, ConnectState("Me", "Not connected"), stats = stats) }
        rule.onNode(hasText("Settings") and isSelectable()).performClick(); rule.onNodeWithText("Your stats").performClick()
        rule.onNodeWithText("Nothing here yet", substring = true).assertExists()
        var s = Stats(); listOf(3, 0, 12, 7, 0, 21, 9).forEachIndexed { i, min -> s = s.add(Day(19_994L + i, Talk(min * 60_000L, min * 14, 71L * min * 100, min * 100L, 80 + min, min / 4), min * 90_000L, if (min > 0) 1 else 0, min * 400_000L, 3_000_000, 900_000, 14)) }
        repeat(9) { s = s.played("Second Wind", "Odd Meridian") }; repeat(4) { s = s.played("The View From Here, After All of Those Stairs", "Odd Meridian") }; s = s.played("Chalk Dust", "Paper Engines"); stats = s
        rule.onNodeWithText("71 dB").assertExists(); rule.onNodeWithText("4.3 s").assertExists(); save("stats-1")
        rule.onNodeWithContentDescription("Friday 9 min", substring = true).performScrollTo().performTouchInput { click(percentOffset(0.35f, 0.5f)) }
        rule.onNodeWithText("Monday").assertExists(); save("stats-2")
        rule.onNodeWithText("Clear stats").performScrollTo(); save("stats-3"); style = AppStyle.TERMINAL; palette = Palette.SUNSET; rule.onNodeWithText("Average level").performScrollTo(); save("stats-4")
    }
}
