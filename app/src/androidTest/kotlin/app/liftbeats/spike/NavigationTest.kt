package app.liftbeats.spike

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.voice.DuckSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private lateinit var store: Store
    private lateinit var style: AppStyle
    private lateinit var before: Triple<ThemeMode, Palette, DuckSettings>

    @Before fun open() {
        store = Store(rule.activity)
        style = store.style
        before = Triple(store.theme, store.palette, store.duck)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Sample songs").fetchSemanticsNodes().isNotEmpty() }
    }
    @After fun restore() { store.style = style; store.theme = before.first; store.palette = before.second; store.duck = before.third }

    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()

    @Test fun everySectionOpens() {
        tab("Connect"); rule.onNodeWithText("Create a room").assertIsDisplayed()
        tab("Settings"); rule.onNodeWithText("Appearance").assertIsDisplayed()
        tab("Music"); rule.onNodeWithText("Open a music file").assertIsDisplayed()
    }

    @Test fun albumOpensAndSurvivesSwitchingTabs() {
        rule.onNodeWithText("Albums").performClick()
        rule.onNodeWithText("Low Lights").performClick()
        rule.onNodeWithText("Night Tram").assertIsDisplayed()
        tab("Connect"); tab("Music")
        rule.onNodeWithText("Night Tram").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("First Set").assertExists()
    }

    @Test fun sampleSongsSayTheyCannotPlay() {
        rule.onNodeWithText("Chalk Dust").performClick()
        rule.onNodeWithText("Sample songs cannot play", substring = true).assertIsDisplayed()
    }

    @Test fun microphoneVolumeIsSaved() {
        val old = store.micGainDb
        try {
            tab("Settings")
            for (db in listOf(12, -20, 0)) {
                rule.onNodeWithContentDescription("Microphone volume").performScrollTo()
                    .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(db.toFloat()) }
                rule.waitForIdle()
                assertEquals(db, store.micGainDb)
            }
            rule.onNodeWithText("Normal").assertExists()
        } finally { store.micGainDb = old }
    }

    @Test fun settingsAreSaved() {
        tab("Settings")
        rule.onNodeWithText("Light").performClick(); rule.onNodeWithText("Arcade").performScrollTo().performClick(); rule.onNodeWithText("Ocean").performClick()
        val lower = rule.onNodeWithText("Lower my music").performScrollTo()
        if (!store.duck.enabled) lower.performClick()
        rule.onNodeWithContentDescription("Lower by").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(20f) }
        rule.waitForIdle()
        assertEquals(DuckSettings(true, 20), store.duck)
        lower.performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Lower by").assertDoesNotExist()
        assertEquals(DuckSettings(false, 20), store.duck)
        assertEquals(ThemeMode.LIGHT, store.theme); assertEquals(AppStyle.ARCADE, store.style); assertEquals(Palette.OCEAN, store.palette)
    }
}
