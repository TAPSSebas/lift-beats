package app.liftbeats.spike

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.LiftTheme
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.design.isDark
import app.liftbeats.link.Invite
import app.liftbeats.music.Library
import app.liftbeats.music.MusicActions
import app.liftbeats.music.NowPlaying
import app.liftbeats.music.Song
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsState
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/** Connects the screens to Android: permissions, pickers, links and the background service. */
class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<SpikeService?>(null)
    private var notice by mutableStateOf<String?>(null)
    private lateinit var store: Store
    private var afterPermission: (() -> Unit)? = null
    private var linked by mutableStateOf<Invite?>(null)
    private var theme by mutableStateOf(ThemeMode.DARK)
    private var palette by mutableStateOf(Palette.MONO)
    private var style by mutableStateOf(AppStyle.DOTS)
    private var name by mutableStateOf("")
    private var prefer5Ghz by mutableStateOf(false)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as SpikeService.LocalBinder).service
        }
        override fun onServiceDisconnected(name: ComponentName) { service = null }
    }

    private val required: List<String>
        get() = listOf(Manifest.permission.RECORD_AUDIO) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = afterPermission
        afterPermission = null
        if (missing().isEmpty()) next?.invoke()
        else notice = "Lift Beats needs Microphone and Nearby devices to work. Allow them in Android Settings, under Apps."
    }

    private val scan = registerForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@registerForActivityResult
        val invite = Invite.decode(text)
        if (invite == null) notice = "That is not a Lift Beats code." else join(invite)
    }

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val title = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Selected song"
        withService(needsMic = false) { it.playMusic(uri, title) }
    }

    private fun missing() = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** Runs [block] with permissions granted and the service in the foreground, so it survives screen-off. */
    private fun withService(needsMic: Boolean = true, block: (SpikeService) -> Unit) {
        notice = null
        val go: () -> Unit = {
            service?.let { SpikeService.start(this); block(it) } ?: run { notice = "Still starting. Try again." }
        }
        if (!needsMic || missing().isEmpty()) go() else {
            afterPermission = go
            permissions.launch(
                (required + if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS)
                else listOf(Manifest.permission.ACCESS_COARSE_LOCATION)).toTypedArray(),
            )
        }
    }

    private fun join(invite: Invite) = withService { it.join(invite) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val invite = InviteLink.parse(intent.data)
        if (invite == null) notice = "That invite link is incomplete or damaged. Ask your friend to send it again." else linked = invite
    }

    private fun shareInvite(invite: Invite) {
        val text = "Join my Lift Beats room: ${InviteLink.of(invite)}"
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "Send invite"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        theme = store.theme
        palette = store.palette
        style = store.style
        name = store.name
        prefer5Ghz = store.prefer5Ghz
        if (savedInstanceState == null) openLink(intent) // Not again after a rotation.
        bindService(Intent(this, SpikeService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent {
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            LiftTheme(theme, palette, style) {
                service?.let { s ->
                    val ui by s.ui.collectAsState()
                    LiftApp(
                        library = Library.SAMPLE,
                        now = ui.musicTitle?.let { NowPlaying(it, ui.musicPlaying, ui.musicRepeat) },
                        connect = connectState(ui), settings = settingsState(ui),
                        friendLevel = { s.friendLevel },
                        music = musicActions, room = roomActions, options = settingsActions,
                        notice = notice ?: ui.problem, onNoticeSeen = { notice = null; s.clearProblem() },
                        linkOpened = linked != null, onLinkAnswer = { yes ->
                            val invite = linked
                            linked = null
                            if (yes && invite != null) join(invite)
                        },
                    )
                }
            }
        }
    }

    override fun onDestroy() { unbindService(connection); super.onDestroy() }

    private fun connectState(ui: UiState) = ConnectState(
        name = name, status = ui.status, active = ui.active, canRejoin = !ui.active && store.lastHost != null,
        inviteCode = ui.inviteCode, members = ui.members, onCall = ui.onCall, openMic = ui.openMic, holding = ui.holding,
        friendTalking = ui.friendTalking, elapsedSec = ui.elapsedSec, drops = ui.drops,
        lostPercent = ui.stats?.let { val total = it.framesPlayed + it.framesLost; if (total == 0L) null else it.framesLost * 100.0 / total },
        microphone = SpikeService.micName(ui.stats?.micType), output = SpikeService.outputName(ui.stats?.outputType),
    )

    private fun settingsState(ui: UiState) = SettingsState(
        theme = theme, palette = palette, style = style, mic = ui.mic, micGainDb = ui.micGainDb, loudness = ui.loudness, duck = ui.duck, talkingDb = ui.talkingDb,
        inRoom = ui.active, prefer5Ghz = prefer5Ghz, version = BuildConfig.VERSION_NAME, messages = ui.log,
    )

    private val musicActions = object : MusicActions {
        override fun openFile() { notice = null; pick.launch(arrayOf("audio/*", "application/ogg")) }
        override fun playPause() = withService(needsMic = false) { it.toggleMusic() }
        override fun seekTo(ms: Long) { service?.seekMusic(ms) }
        override fun setRepeat(on: Boolean) { service?.setRepeat(on) }
        override fun positionMs() = service?.musicPositionMs ?: 0
        override fun durationMs() = service?.musicDurationMs ?: 0
        override fun play(song: Song) { notice = "Sample songs cannot play. Use Open a music file instead." }
    }

    private val roomActions = object : ConnectActions {
        override fun rename(name: String) { this@MainActivity.name = name; store.name = name }
        override fun host() = withService { it.host() }
        override fun scan() {
            notice = null
            scan.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
                    .setOrientationLocked(false).setPrompt("Scan the code on your friend's phone"),
            )
        }
        override fun rejoin() { store.lastHost?.let(::join) }
        override fun shareInvite() { service?.ui?.value?.inviteCode?.let(Invite::decode)?.let { this@MainActivity.shareInvite(it) } }
        override fun leave() { service?.leave() }
        override fun hold(on: Boolean) { service?.setHolding(on) }
        override fun openMic(on: Boolean) { service?.setOpenMic(on) }
    }

    private val settingsActions = object : SettingsActions {
        override fun setTheme(mode: ThemeMode) { theme = mode; store.theme = mode }
        override fun setPalette(palette: Palette) { this@MainActivity.palette = palette; store.palette = palette }
        override fun setStyle(style: AppStyle) { this@MainActivity.style = style; store.style = style }
        override fun setMic(choice: MicChoice) { service?.setMic(choice) }
        override fun setMicGain(db: Int) { service?.setMicGain(db) }
        override fun setLoudness(settings: LoudnessSettings) { service?.setLoudness(settings) }
        override fun setDuck(settings: DuckSettings) { service?.setDuck(settings) }
        override fun setPrefer5Ghz(on: Boolean) { prefer5Ghz = on; store.prefer5Ghz = on }
        override fun shareMessages() {
            val ui = service?.ui?.value ?: return
            val text = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Lift Beats ${BuildConfig.VERSION_NAME}: ${ui.status}\n" + ui.log.joinToString("\n"))
            startActivity(Intent.createChooser(text, "Share messages"))
        }
    }
}
