package app.liftbeats.spike

import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.library.Library
import app.liftbeats.library.MusicLibrary
import app.liftbeats.library.Song
import app.liftbeats.player.MusicPlayer
import app.liftbeats.player.Repeat
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Plays real files, one per format, from the folder Music/LiftTest on the phone. */
class PlaybackTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(MusicLibrary.PERMISSION)
    /** Android only lets an app start making sound while it is visible. */
    @get:Rule val screen = ActivityScenarioRule(MainActivity::class.java)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private lateinit var player: MusicPlayer
    private lateinit var library: Library
    private lateinit var songs: List<Song>

    private fun <T> main(block: () -> T): T { var r: T? = null; instrumentation.runOnMainSync { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun waitFor(what: String, ms: Long = 8_000, test: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!main(test)) { assertTrue("$what: ${main { player.state.value.copy(queue = emptyList()) }}", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @Before fun find() {
        player = main { MusicPlayer.get(context) }
        main { player.setBoost(0); player.clearProblem(); player.setShuffle(false); player.setRepeat(Repeat.OFF); MusicLibrary.get(context).refresh() }
        Thread.sleep(500)
        waitFor("scan") { !MusicLibrary.get(context).state.value.loading }
        library = main { MusicLibrary.get(context).state.value.library }
        songs = library.songs().filter { it.folder == "LiftTest" }
        assumeTrue("Copy the test songs to the phone first", songs.isNotEmpty())
    }
    @After fun stop() = main { player.pause() }

    @Test fun everyFormatPlaysAndSeeks() {
        assertEquals("one song per format: ${songs.map { it.title }}", 6, songs.size)
        songs.forEachIndexed { i, song ->
            main { player.play(songs, i) }
            waitFor("${song.title} starts") { player.state.value.song == song && player.state.value.playing && player.positionMs > 300 }
            main { player.seekTo(12_000) }
            waitFor("${song.title} seeks") { player.positionMs in 12_200..19_000 }
            assertNull(main { player.state.value.problem })
        }
    }

    @Test fun waveformShowsWhereTheSoundIs() = kotlinx.coroutines.runBlocking {
        val loud = library.songs().firstOrNull { it.folder == "LiftWave" } ?: return@runBlocking assumeTrue("Copy the drop test song first", false)
        java.io.File(context.cacheDir, "waves").deleteRecursively()
        val started = System.nanoTime(); val bars = app.liftbeats.player.Waveform(context).of(loud.id)!!; println("waveform took ${(System.nanoTime() - started) / 1_000_000} ms")
        // The song is quiet for its first half and loud after that.
        assertTrue("${bars.toList()}", bars.take(56).average() < 0.3 && bars.drop(64).average() > 0.7)
        songs.forEach { assertNotNull(it.title, app.liftbeats.player.Waveform(context).of(it.id)) }
    }

    @Test fun tagsAndCoversAreRead() {
        val mp3 = songs.first { it.title.endsWith("mp3") }
        assertEquals("Test Artist", mp3.artist); assertEquals("Test Album", mp3.album); assertTrue(mp3.durationMs in 19_000..21_000)
        assertNotNull("cover", kotlinx.coroutines.runBlocking { MusicLibrary.get(context).artwork(mp3.id, 160) })
    }

    @Test fun lockScreenControlsAppearAndBoostWorks() {
        main { player.play(songs, 0); player.setBoost(10) }
        waitFor("plays") { player.state.value.playing }
        val manager = context.getSystemService(NotificationManager::class.java)
        waitFor("media notification") { manager.activeNotifications.any { it.notification.category == "transport" || it.notification.extras.containsKey("android.mediaSession") } }
        waitFor("boost") { player.boosted }; assertEquals(10, main { player.state.value.boostDb }); main { player.setBoost(0) }
        assertFalse(main { player.boosted })
    }

    @Test fun shuffleAndQueueChangesDoNotInterrupt() {
        main { player.play(songs, 2) }
        waitFor("plays") { player.state.value.playing && player.positionMs > 500 }
        val before = main { player.state.value.song }
        main { player.setShuffle(true) }
        assertEquals(before, main { player.state.value.song }); assertTrue(main { player.positionMs } > 400)
        assertEquals(songs.toSet(), main { player.state.value.queue.toSet() })
        main { player.setShuffle(false) }
        assertEquals(songs, main { player.state.value.queue }); assertEquals(2, main { player.state.value.index })
        main { player.move(2, -2); player.remove(5); player.playNext(songs[5]) }
        assertEquals(before, main { player.state.value.song }); assertTrue(main { player.state.value.playing })
        assertEquals(songs[5], main { player.state.value.queue[1] })
        main { player.next() }
        waitFor("next") { player.state.value.song == songs[5] && player.state.value.playing }
    }

    @Test fun finishedQueueStartsAgainFromTheTop() {
        main { player.play(songs.take(2), 1) }
        waitFor("plays") { player.state.value.playing }
        main { player.seekTo(player.durationMs - 700) }
        waitFor("ends") { !player.state.value.playing && context.getSharedPreferences("player", Context.MODE_PRIVATE).getLong("position", -1) == 0L }
        main { player.playPause() }
        waitFor("starts again") { player.state.value.playing && player.state.value.index == 0 && player.positionMs in 100..5_000 }
    }

    @Test fun missingFileIsSkippedWithAMessage() {
        val gone = Song("content://media/external/audio/media/999999999", "Gone", "x", "y", "z", 1000)
        main { player.play(listOf(gone, songs[0]), 0) }
        waitFor("skips") { player.state.value.song == songs[0] && player.state.value.playing }
        assertTrue(main { player.state.value.problem }!!.contains("Gone could not be opened"))
        main { player.play(listOf(gone), 0) }
        waitFor("stops") { !player.state.value.playing && player.state.value.problem != null }
    }
}
