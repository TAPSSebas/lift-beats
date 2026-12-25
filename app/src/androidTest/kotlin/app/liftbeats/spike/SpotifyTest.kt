package app.liftbeats.spike

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.music.MusicActions
import app.liftbeats.player.Spotify
import app.liftbeats.player.SpotifyState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Spotify itself cannot be installed on the virtual phone, so a pretend player takes its place. */
class SpotifyTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun <T> main(block: () -> T): T { var r: T? = null; instrumentation.runOnMainSync { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun shell(command: String) = instrumentation.uiAutomation.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    private fun waitFor(what: String, test: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!main(test)) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @Test fun anotherPlayerIsShownAndControlledOnlyWithAccess() {
        val listener = "${context.packageName}/app.liftbeats.player.MediaAccess"
        val commands = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun playback(state: Int) = PlaybackState.Builder().setState(state, 0, 1f).setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT).build()
        val session = main {
            MediaSession(context, "pretend").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() { commands += "play"; setPlaybackState(playback(PlaybackState.STATE_PLAYING)) }
                    override fun onPause() { commands += "pause"; setPlaybackState(playback(PlaybackState.STATE_PAUSED)) }
                    override fun onSkipToNext() { commands += "next" }
                })
                setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Far Away").putString(MediaMetadata.METADATA_KEY_ARTIST, "Somebody").build())
                setPlaybackState(playback(PlaybackState.STATE_PLAYING)); isActive = true
            }
        }
        val spotify = main { Spotify(context, context.packageName) }
        try {
            shell("cmd notification disallow_listener $listener"); Thread.sleep(500)
            main { spotify.refresh() }
            assertFalse(spotify.state.value.allowed); assertNull(spotify.state.value.title)
            shell("cmd notification allow_listener $listener")
            waitFor("connected") { spotify.refresh(); spotify.state.value.title == "Far Away" && spotify.state.value.playing }
            main { spotify.lower(true); spotify.lower(false); spotify.playPause() }; waitFor("paused") { !spotify.state.value.playing }
            main { spotify.playPause() }; waitFor("plays") { spotify.state.value.playing }
            main { spotify.next() }; waitFor("next") { "next" in commands }
            assertEquals(listOf("pause", "play", "next"), commands.toList())
            main { session.release() }; waitFor("gone") { spotify.state.value.title != "Far Away" }
        } finally { shell("cmd notification disallow_listener $listener"); main { session.release() } }
    }

    @Test fun screensForEveryStage() {
        var music by mutableStateOf(PRETEND_MUSIC); val calls = mutableListOf<String>()
        val actions = object : MusicActions by noActions<MusicActions>() {
            override fun connectSpotify() { calls += "connect" }
            override fun spotifyPlayPause() { calls += "pause" }
            override fun openSpotify() { calls += "open" }
        }
        rule.setContent { PretendApp(ThemeMode.DARK, Palette.VOLT, AppStyle.SMOOTH, ConnectState("Me", "Not connected"), music, actions) }
        rule.onNodeWithText("Spotify").assertDoesNotExist()
        rule.onNode(hasText("Settings") and isSelectable()).performClick(); rule.onNodeWithText("Connect and control it").performClick()
        rule.onNodeWithText("Spotify is not installed").assertExists(); rule.onNodeWithContentDescription("Back").performClick()
        music = music.copy(spotify = SpotifyState(installed = true))
        // On screen straight away, without scrolling.
        rule.onNode(hasText("Music") and isSelectable()).performClick(); rule.onNodeWithText("Tap to connect").assertIsDisplayed().performClick()
        rule.onNodeWithText("Turn on access").performClick()
        rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs("spotify-off")
        music = music.copy(spotify = SpotifyState(true, true, "Far Away", "Somebody", playing = true), player = music.player.copy(playing = false))
        rule.onNodeWithText("Spotify: Somebody").assertDoesNotExist() // The page itself has the controls.
        rule.onNodeWithText("Open Spotify").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Back").performScrollTo().performClick(); rule.onNodeWithText("Spotify: Somebody").assertIsDisplayed()
        rule.onRoot().captureToImage().asAndroidBitmap().saveAs("spotify-on")
        rule.onNodeWithText("Spotify: Somebody").performClick()
        rule.onNodeWithContentDescription("Pause").performScrollTo().performClick(); assertEquals(listOf("connect", "open", "pause"), calls)
        rule.onNodeWithContentDescription("Back").performScrollTo().performClick()
        // Whichever played last keeps the bar.
        music = music.copy(spotify = music.spotify.copy(playing = false)); rule.onNodeWithText("Spotify: Somebody").assertIsDisplayed()
        music = music.copy(player = music.player.copy(playing = true)); rule.onNodeWithText("Spotify: Somebody").assertDoesNotExist()
    }
}
