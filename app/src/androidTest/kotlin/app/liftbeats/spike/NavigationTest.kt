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
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Playlists").fetchSemanticsNodes().isNotEmpty() }
    }
    @After fun restore() { store.style = style; store.theme = before.first; store.palette = before.second; store.duck = before.third }

    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()

    @Test fun everySectionOpens() {
        tab("Connect"); rule.onNodeWithText("Create a room").assertIsDisplayed()
        tab("Settings"); rule.onNodeWithText("Appearance").assertIsDisplayed()
        tab("Music"); rule.onNodeWithText("Playlists").assertIsDisplayed()
    }

    @Test fun creditsAreAtTheEndOfSettings() {
        tab("Settings"); rule.onNodeWithText("Made by TAPSSebas").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Drawing of a grinning rabbit", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun microphoneVolumeIsSaved() {
        val old = store.micGainDb
        try {
            tab("Settings")
            for (db in listOf(12, 30, -20)) {
                rule.onNodeWithContentDescription("Microphone volume").performScrollTo()
                    .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(db.toFloat()) }
                rule.waitForIdle()
                assertEquals(db, store.micGainDb)
            }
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
