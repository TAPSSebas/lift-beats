package app.liftbeats.spike

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.jam.*
import app.liftbeats.library.MusicLibrary
import app.liftbeats.link.*
import app.liftbeats.player.MusicPlayer
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.nio.channels.FileChannel
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/** This phone as the guest: it opens a friend's invite link and joins the friend's room over the same Wi-Fi. */
class GuestTest {
    @get:Rule(order = 0) val rights: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO, Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val tools = InstrumentationRegistry.getInstrumentation(); private val context = tools.targetContext
    private val identity = HostIdentity.create(); private val port = identity.invite.port
    private val store = Store(context); private val openMic = store.openMic; private val lastHost = store.lastHost
    private val voices = CopyOnWriteArrayList<VoiceFrame>()
    private lateinit var host: HostSession; private lateinit var multi: MultiLink; private lateinit var jam: JamHost
    private val files = JamFiles(File(context.cacheDir, "friend-host"), 0)
    @Volatile private var view = JamView()
    private val announcer = Nearby(context) {}
    private val player by lazy { main { MusicPlayer.get(context) } }
    private fun <T> main(block: () -> T): T { var r: T? = null; tools.runOnMainSync { r = block() }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun shown(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun until(what: String, ms: Long = 30_000, test: () -> Boolean) = rule.waitUntil(what, ms) { test() }
    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs(name) }

    @Before fun openFriendsRoom() {
        Assume.assumeNotNull(context.getSystemService(ConnectivityManager::class.java).wifiNetwork())
        store.openMic = false
        multi = MultiLink().apply { add(UdpLink(hostSocket(port))) }
        host = HostSession(multi, identity, "Hana", object : SessionListener {
            override fun onVoice(frame: VoiceFrame) { voices += frame }
            override fun onApp(from: String?, data: ByteArray) = jam.onMessage(from, data)
        })
        jam = JamHost(files, { "Hana" }, object : JamListener {
            override fun onView(view: JamView) { this@GuestTest.view = view }
            override fun onProblem(problem: JamProblem, title: String?) = Unit
        }, host::guestNames) { to, data, bulk -> host.sendApp(data, to, bulk) }
        host.start(); jam.start(); announcer.announce(Announcement(identity.invite, "Hana ${System.nanoTime() % 100_000}", true, port))
        assertNotNull("announced", runBlocking { Nearby(context) {}.find(identity.invite, 20_000, bluetooth = false) })
    }
    @After fun close() {
        if (shown("Leave")) rule.onNodeWithText("Leave").performClick()
        announcer.stopAnnouncing(); jam.close(); host.close(); store.openMic = openMic; store.lastHost = lastHost
    }

    @Test fun joinThroughALinkListenTalkAndLeave() {
        val library = main { MusicLibrary.get(context).also { it.refresh() } }
        until("songs") { library.state.value.library.songs().any { it.folder == "LiftTest" } }
        val mine = library.state.value.library.songs().first { it.folder == "LiftTest" && it.title.contains("flac") }
        rule.activityRule.scenario.onActivity { it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("liftbeats://join?i=${identity.invite.encode()}")).setClass(it, MainActivity::class.java)) }
        until("asks first") { shown("Join this room?") }; rule.onNodeWithText("Join").performClick()
        until("connected") { shown("Connected") && shown("Hana") && host.guestNames().isNotEmpty() }
        // The friend's song, which this phone does not have.
        val file = File(context.cacheDir, "hana.mp3")
        context.contentResolver.openInputStream(Uri.parse(library.state.value.library.songs().first { it.folder == "LiftTest" && it.title.contains("mp3") }.id))!!.use { i -> file.outputStream().use { o -> i.copyTo(o); o.write(ByteArray(5)) } }
        val (key, size) = files.offer { FileChannel.open(file.toPath()) }
        jam.add(JamSong(key, "Hana's Song", "Hana", "Album", 20_000, size))
        until("plays here") { player.state.value.let { it.playing && it.song?.title == "Hana's Song" } && main { player.positionMs } > 3_000 }
        val a = main { player.positionMs }; val b = view.positionAt(jamNow()); assertTrue("here $a, there $b", abs(a - b) < 400); save("guest-room")
        // Ours, which the friend does not have.
        rule.onNode(hasText("Music") and isSelectable()).performClick()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(mine.title, substring = true))
        rule.onAllNodesWithContentDescription("Options for ${mine.title}")[0].performClick(); rule.onNodeWithText("Play for everyone").performClick()
        until("friend has both") { view.items.size == 2 && view.items[1].song.key in view.ready }
        // Talking reaches the friend.
        rule.onNode(hasText("Connect") and isSelectable()).performClick()
        rule.onNodeWithText("Hold to talk").performTouchInput { down(center) }; until("voice") { voices.size > 25 }; rule.onNodeWithText("Microphone live").performTouchInput { up() }
        until("the end is marked") { voices.any { it.last } }
        jam.next(view.currentId!!); until("our song") { player.state.value.song?.title == mine.title && main { player.positionMs } > 1_000 }
        rule.onNodeWithText("Leave").performClick(); until("left") { shown("Create a room") && host.guestNames().isEmpty() }; assertNull(player.state.value.shared); assertFalse(player.state.value.playing)
    }

    @Test fun theFriendClosingTheRoomIsExplained() {
        rule.activityRule.scenario.onActivity { it.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("liftbeats://join?i=${identity.invite.encode()}")).setClass(it, MainActivity::class.java)) }
        until("asks first") { shown("Join this room?") }; rule.onNodeWithText("Join").performClick(); until("connected") { shown("Connected") && shown("Hana") }
        host.close(); until("explained") { shown("The host ended the room.") && shown("Create a room") }
    }
}
