package app.liftbeats.spike

import android.Manifest
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.jam.*
import app.liftbeats.library.MusicLibrary
import app.liftbeats.library.Song
import app.liftbeats.link.*
import app.liftbeats.player.MusicPlayer
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.math.abs

/** A real room on this phone, with a second person who joins it over the phone's own network. */
class SharedQueueTest {
    @get:Rule(order = 0) val rights: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO, Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation(); private val context = tools.targetContext
    private val store = Store(context); private val before = store.openMic
    private val player by lazy { main { MusicPlayer.get(context) } }
    private fun <T> main(block: () -> T): T { var r: T? = null; tools.runOnMainSync { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun until(what: String, ms: Long = 25_000, test: () -> Boolean) = rule.waitUntil(what, ms) { test() }

    private inner class Friend : SessionListener, JamListener {
        @Volatile var view = JamView(); @Volatile var problem: JamProblem? = null
        val files = JamFiles(File(context.cacheDir, "friend"), 0)
        val session: GuestSession = GuestSession(UdpLink(DatagramSocket()), InetSocketAddress(InetAddress.getByName("127.0.0.1"), store.identity.invite.port), store.identity.invite, "Ana", this)
        val jam = JamGuest(files, this) { _, data, bulk -> session.sendApp(data, bulk = bulk) }
        override fun onApp(from: String?, data: ByteArray) = jam.onMessage(from, data)
        override fun onView(view: JamView) { this.view = view }
        override fun onProblem(problem: JamProblem, title: String?) { this.problem = problem }
        val now get() = view.positionAt(jamNow())
    }
    private var friend: Friend? = null
    private lateinit var songs: List<Song>

    @Before fun open() {
        val library = main { MusicLibrary.get(context).also { it.refresh() } }
        until("songs") { library.state.value.library.songs().any { it.folder == "LiftTest" } }
        songs = library.state.value.library.songs().filter { it.folder == "LiftTest" }.sortedBy { it.title }; Assume.assumeTrue(songs.size >= 3)
        player.state.value; main { player.play(songs, 1); player.pause() }
        store.openMic = false
        rule.waitUntil(5_000) { shown("Connect") }
        rule.onNode(hasText("Connect") and isSelectable()).performClick(); rule.onNodeWithText("Create a room").performClick(); until("open") { shown("Room open") }
        friend = Friend().also { it.session.start(); it.jam.start() }; until("friend") { shown("Ana") }
    }
    @After fun leave() {
        friend?.let { it.jam.close(); it.session.close() }; store.openMic = before
        while (rule.onAllNodes(hasText("Connect") and isSelectable()).fetchSemanticsNodes().isEmpty()) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        rule.onNode(hasText("Connect") and isSelectable()).performClick(); rule.onNodeWithText("Leave").performScrollTo(); save("leaving"); rule.onNodeWithText("Leave").performClick(); Thread.sleep(3_000); save("left"); until("left") { shown("Create a room") }
        until("own queue is back") { player.state.value.let { it.shared == null && it.queue.map { s -> s.id } == songs.map { s -> s.id } && it.index == 1 && !it.playing } }
        until("copies are gone") { File(context.cacheDir, "room-songs").listFiles().isNullOrEmpty() }
    }
    /** Wide, because the virtual phone's sound clock wanders by 0.2 seconds on its own. */
    private fun gap(): Long { val a = main { player.positionMs }; return a - friend!!.now }
    private fun inStep() { var since = 0L; until("in step", 12_000) { if (abs(gap()) >= 250) since = 0L else if (since == 0L) since = jamNow(); Thread.sleep(50); since != 0L && jamNow() - since > 1_500 }; one() }
    private fun one() { val a = main { player.positionMs }; val b = friend!!.now; assertTrue("phone at $a, friend at $b", abs(a - b) < 300) }

    @Test fun songsTravelBothWaysAndPlayInStep() {
        val f = friend!!
        // Our song, through the menu.
        rule.onNode(hasText("Music") and isSelectable()).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(songs[0].title, substring = true))
        rule.onAllNodesWithContentDescription("Options for ${songs[0].title}")[0].performClick(); rule.onNodeWithText("Play for everyone").performClick()
        until("friend has it") { f.view.ready.size == 1 && f.view.playing && !f.view.waiting }
        until("we play") { player.state.value.let { it.playing && it.shared != null } && main { player.positionMs } > 3_500 }; inStep()
        // The friend's song, which this phone does not have.
        val file = File(context.cacheDir, "theirs.mp3"); context.contentResolver.openInputStream(android.net.Uri.parse(songs.first { it.title.contains("mp3") }.id))!!.use { i -> file.outputStream().use { i.copyTo(it); it.write(ByteArray(3)) } }
        val (key, size) = f.files.offer { java.nio.channels.FileChannel.open(file.toPath()) }
        f.jam.add(JamSong(key, "Their Song", "Someone", "Album", 20_000, size)); until("listed") { player.state.value.queue.size == 2 }
        rule.onNode(SemanticsMatcher("opens player") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == "Open player" }).performClick()
        rule.onNodeWithText("Playing for everyone", substring = true).assertExists(); save("shared-player")
        rule.onNodeWithContentDescription("Next song").performClick()
        until("their song plays here") { player.state.value.song?.title == "Their Song" && main { player.positionMs } > 1_500 }; inStep()
        rule.onNodeWithContentDescription("Queue").performClick(); rule.onNodeWithText("added by Ana", substring = true).assertExists(); save("shared-queue")
        // Buttons work for everyone, from either side.
        f.jam.pause(); until("paused") { !player.state.value.playing }
        f.jam.seek(f.view.currentId!!, 12_000); main { player.playPause() }; until("goes on for both") { f.view.playing && f.now > 12_500 }; until("sought") { main { player.positionMs } > 12_800 }
        rule.activityRule.scenario.onActivity { StatsKeeper.get(context) }
        until("listening is counted") { StatsKeeper.get(context).state.value.let { it.days.last().togetherMs > 5_000 && it.days.last().rooms > 0 && "Their Song\nSomeone" in it.plays } }
        until("ends") { player.state.value.shared == null && f.view.currentId == null }
    }

    @Test fun notPlayingAlongLeavesOwnMusicAlone() {
        main { player.playPause() }; until("own music") { player.state.value.playing }
        rule.onNodeWithText("Play along").performScrollTo().performClick()
        val f = friend!!; val file = File(context.cacheDir, "x.mp3"); context.contentResolver.openInputStream(android.net.Uri.parse(songs[0].id))!!.use { i -> file.outputStream().use { i.copyTo(it) } }
        val (key, size) = f.files.offer { java.nio.channels.FileChannel.open(file.toPath()) }; f.jam.add(JamSong(key, "Theirs", "S", "A", 20_000, size))
        until("friend plays") { f.view.playing && !f.view.waiting && f.now > 500 }; assertNull(player.state.value.shared); assertTrue(player.state.value.playing)
        rule.onNodeWithText("Play along").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); until("falls in") { player.state.value.shared != null && main { player.positionMs } > 2_000 }; inStep()
        rule.onNodeWithText("Song 1 of 1, added by Ana").performScrollTo(); save("shared-connect")
    }

    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs(name) }
}
