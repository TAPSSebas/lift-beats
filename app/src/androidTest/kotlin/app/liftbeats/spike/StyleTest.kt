package app.liftbeats.spike

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import org.junit.Rule
import org.junit.Test

/** Opens every screen in every style, dark and light, and saves pictures to look at. */
class StyleTest {
    @get:Rule val rule = createComposeRule()
    private var style by mutableStateOf(AppStyle.SMOOTH)
    private var mode by mutableStateOf(ThemeMode.DARK)

    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()
    private fun hasClickLabel(label: String) = SemanticsMatcher("click label $label") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == label }
    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs("$name-$style-$mode") }

    @Test fun everyScreenWorksInEveryStyle() {
        val palettes = Palette.entries
        rule.setContent {
            PretendApp(mode, palettes[style.ordinal % palettes.size], style, ConnectState("Me", "Room open", active = true, openMic = true))
        }
        for (m in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) for (s in AppStyle.entries) {
            mode = m; style = s
            tab("Music"); rule.onNodeWithText("Night Tram").assertIsDisplayed(); save("music")
            tab("Connect"); rule.onNodeWithText("Microphone live").assertIsDisplayed(); save("connect")
            tab("Settings"); rule.onNodeWithText(s.note).performScrollTo().assertIsDisplayed(); save("settings")
            rule.onNode(hasClickLabel("Open player")).performClick()
            rule.onNodeWithContentDescription("Repeating all").performScrollTo().assertIsDisplayed(); save("player")
            rule.onNodeWithContentDescription("Close player").performScrollTo().performClick()
        }
    }
}
