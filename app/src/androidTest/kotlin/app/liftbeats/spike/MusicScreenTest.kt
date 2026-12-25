package app.liftbeats.spike

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.library.LibraryState
import app.liftbeats.library.Playlists
import app.liftbeats.library.Song
import app.liftbeats.music.MusicActions
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class MusicScreenTest {
    @get:Rule val rule = createComposeRule()
    private var state by mutableStateOf(PRETEND_MUSIC)
    private val played = mutableListOf<Pair<List<Song>, Int>>()
    private val seeks = mutableListOf<Long>()
    private val actions = object : MusicActions by noActions<MusicActions>() {
        override fun play(songs: List<Song>, index: Int) { played += songs to index }
        override fun seekTo(ms: Long) { seeks += ms }
        override fun changePlaylists(change: (Playlists) -> Playlists) { state = state.copy(playlists = change(state.playlists)) }
    }

    @Before fun open() = rule.setContent {
        PretendApp(ThemeMode.DARK, Palette.VOLT, AppStyle.SMOOTH, ConnectState("Me", "Not connected"), state, actions)
    }

    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()
    private fun list() = rule.onNode(hasScrollToIndexAction())

    @Test fun albumOpensAndSurvivesSwitchingTabs() {
        rule.onNodeWithText("Albums").performClick()
        rule.onNodeWithText("Low Lights").performClick()
        rule.onNodeWithText("Night Tram").performClick()
        assertEquals(listOf("Night Tram", "Glass Harbour"), played.single().first.map { it.title })
        tab("Connect"); tab("Music")
        rule.onNodeWithText("Night Tram").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("First Set").assertExists()
    }

    @Test fun searchFindsAndPlays() {
        rule.onNode(hasSetTextAction()).performTextInput("vey glass")
        rule.onNodeWithText("Night Tram").assertDoesNotExist()
        rule.onNodeWithText("Glass Harbour").performClick()
        assertEquals("Glass Harbour", played.single().let { it.first[it.second].title })
        rule.onNodeWithContentDescription("Clear search").performClick()
        list().performScrollToNode(hasText("Night Tram"))
    }

    @Test fun playlistsCanBeMadeFilledRenamedAndDeleted() {
        list().performScrollToNode(hasText("Glass Harbour"))
        rule.onNodeWithContentDescription("Options for Glass Harbour").performClick()
        rule.onNodeWithText("Add to playlist").performClick()
        rule.onNodeWithText("Gym mix").performClick()
        assertEquals(3, state.playlists.all.single().songIds.size)
        list().performScrollToIndex(0)
        rule.onNodeWithText("Playlists").performClick()
        rule.onNodeWithText("New playlist").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("Run"); rule.onNodeWithText("Save").performClick()
        rule.onNodeWithText("Run").performClick()
        rule.onNodeWithContentDescription("Playlist options").performClick(); rule.onNodeWithText("Rename").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Long run"); rule.onNodeWithText("Save").performClick()
        rule.onNodeWithText("Long run").assertExists()
        rule.onNodeWithContentDescription("Playlist options").performClick(); rule.onNodeWithText("Delete playlist").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithText("Gym mix").assertIsDisplayed()
        assertEquals(1, state.playlists.all.size)
    }

    @Test fun missingPermissionIsExplained() {
        state = state.copy(library = LibraryState(loading = false, allowed = false))
        rule.onNodeWithText("Allow access to music").assertIsDisplayed()
        state = state.copy(mustOpenSettings = true)
        rule.onNodeWithText("Open Android Settings").assertIsDisplayed()
    }

    @Test fun scrubbingJumpsAndIsFinerFurtherAway() {
        rule.onNode(SemanticsMatcher("opens player") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open player" }).performClick()
        val bar = rule.onNodeWithContentDescription("Position in the song").performScrollTo()
        bar.performTouchInput { click(centerRight - androidx.compose.ui.geometry.Offset(width * 0.25f, 0f)) }
        assertEquals(45_000f, seeks.last().toFloat(), 1_500f)
        bar.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(width * 0.2f, 0f)); up() }
        assertEquals(42_000f, seeks.last().toFloat(), 1_500f)
        bar.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, -height * 5f)); moveBy(androidx.compose.ui.geometry.Offset(width * 0.2f, 0f)); up() }
        assertEquals("a tenth of the speed", 31_200f, seeks.last().toFloat(), 1_000f)
    }
}
