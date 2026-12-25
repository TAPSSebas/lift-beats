package app.liftbeats.spike

import android.annotation.SuppressLint
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectState
import app.liftbeats.connect.FriendSound
import app.liftbeats.connect.NearbyRoom
import app.liftbeats.connect.SharedMusic
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Buzz
import app.liftbeats.design.LiftTheme
import app.liftbeats.design.LocalBuzz
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.design.isDark
import app.liftbeats.library.LibraryState
import app.liftbeats.library.MusicLibrary
import app.liftbeats.library.Playlists
import app.liftbeats.library.Song
import app.liftbeats.link.Invite
import app.liftbeats.music.LocalArtwork
import app.liftbeats.music.LocalWaveform
import app.liftbeats.music.MusicActions
import app.liftbeats.music.MusicState
import app.liftbeats.player.HeadsetButton
import app.liftbeats.player.MusicPlayer
import app.liftbeats.player.Repeat
import app.liftbeats.player.Spotify
import app.liftbeats.player.Waveform
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsState
import app.liftbeats.settings.Via
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import app.liftbeats.train.TrainActions
import app.liftbeats.train.TrainState
import app.liftbeats.train.weekStart
import app.liftbeats.workout.Log
import app.liftbeats.workout.LogFile
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate
import kotlin.math.roundToInt

/** Android plays its own version of each, follows its touch vibration setting, and picks a substitute on older versions. */
private val Buzz.code get() = when (this) {
    Buzz.TAP -> HapticFeedbackConstantsCompat.CONTEXT_CLICK
    Buzz.ON -> HapticFeedbackConstantsCompat.TOGGLE_ON
    Buzz.OFF -> HapticFeedbackConstantsCompat.TOGGLE_OFF
    Buzz.TICK -> HapticFeedbackConstantsCompat.SEGMENT_TICK
    Buzz.TALK -> HapticFeedbackConstantsCompat.LONG_PRESS
    Buzz.TALK_END -> HapticFeedbackConstantsCompat.GESTURE_END
    Buzz.DONE -> HapticFeedbackConstantsCompat.CONFIRM
}

/** Connects the screens to Android: permissions, pickers, links and the background service. */
class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<RoomService?>(null)
    private var notice by mutableStateOf<String?>(null)
    private lateinit var store: Store
    private var afterPermission: (() -> Unit)? = null
    private var linked by mutableStateOf<Invite?>(null)
    private var theme by mutableStateOf(ThemeMode.DARK)
    private var palette by mutableStateOf(Palette.MONO)
    private var style by mutableStateOf(AppStyle.SMOOTH)
    private val music by lazy { MusicPlayer.get(this) }
    private val spotify by lazy { Spotify.get(this) }
    private val waveform by lazy { Waveform(applicationContext) }
    private val trainer by lazy { Trainer.get(this) }
    private var opened by mutableStateOf<Log?>(null)
    private val library by lazy { MusicLibrary.get(this) }
    private var mustOpenSettings by mutableStateOf(false)
    private var name by mutableStateOf("")
    private var haptics by mutableStateOf(true)
    private var prefer5Ghz by mutableStateOf(false)
    private var looking by mutableStateOf(false)
    private var batteryLimited by mutableStateOf(false)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as RoomService.LocalBinder).service.also { it.visible = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        }
        override fun onServiceDisconnected(name: ComponentName) { service = null }
    }

    private val required: List<String>
        get() = listOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
        ) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = afterPermission
        afterPermission = null
        if (missing().isEmpty()) next?.invoke()
        else notice = "Lift Beats needs Microphone and ${if (Build.VERSION.SDK_INT >= 33) "Nearby devices" else "Nearby devices, and precise Location,"} to work. Allow them in Android Settings, under Apps."
    }

    private val scan = registerForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@registerForActivityResult
        val invite = Invite.decode(text)
        if (invite == null) notice = "That is not a Lift Beats code." else join(invite)
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree -> tree?.let(library::importFolder) }

    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        val text = LogFile.write(trainer.state.value.log)
        copying("Saved. The copy holds all your workouts.", "The copy could not be saved. Try another place.") { (contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(text.toByteArray()) } }
    }

    private val openCopy = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        copying(null, "That is not a Lift Beats training copy, or it is damaged. Nothing was changed.") {
            val log = LogFile.read((contentResolver.openInputStream(uri) ?: throw IOException()).use { it.readBytes() }.decodeToString())
            runOnUiThread { opened = log }
        }
    }

    private fun copying(good: String?, bad: String, work: () -> Unit) {
        lifecycleScope.launch {
            notice = withContext(Dispatchers.IO) { try { work(); good } catch (_: IOException) { bad } catch (_: JSONException) { bad } catch (_: SecurityException) { bad } }
        }
    }

    private val trainActions = object : TrainActions {
        override fun change(how: (Log) -> Log) = trainer.change(how)
        override fun rest(seconds: Int) = trainer.rest(seconds)
        override fun skipRest() = trainer.skipRest()
        override fun export() = saveCopy.launch("lift-beats-training-${LocalDate.now()}.json")
        override fun import() = openCopy.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
        override fun useOpened(yes: Boolean) {
            // A copy never turns sharing on.
            opened?.takeIf { yes }?.let { o -> trainer.skipRest(); trainer.change { it.let { now -> o.copy(sharing = now.sharing) } } }
            opened = null
        }
    }

    private val musicPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // After a second refusal Android stops asking, and only its Settings can change it.
        mustOpenSettings = !granted && !shouldShowRequestPermissionRationale(MusicLibrary.PERMISSION)
        library.refresh()
    }

    private fun missing() = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun withPermissions(go: () -> Unit) {
        notice = null
        if (missing().isEmpty()) go() else {
            afterPermission = go
            permissions.launch(
                (required + if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS)
                else listOf(Manifest.permission.ACCESS_COARSE_LOCATION)).toTypedArray(),
            )
        }
    }

    /** Runs [block] with permissions granted and the service in the foreground, so it survives screen-off. */
    private fun withService(block: (RoomService) -> Unit) = withPermissions {
        look(false)
        service?.let { RoomService.start(this); block(it) } ?: run { notice = "Still starting. Try again." }
    }

    private fun look(on: Boolean) {
        if (looking == on) return
        looking = on
        service?.lookForRooms(on)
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
        open(Intent.createChooser(send, "Send invite"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        theme = store.theme
        palette = store.palette
        style = store.style
        name = store.name
        haptics = store.haptics
        prefer5Ghz = store.prefer5Ghz
        if (savedInstanceState == null) openLink(intent) // Not again after a rotation.
        bindService(Intent(this, RoomService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent {
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            LiftTheme(theme, palette, style) {
                val s = service ?: return@LiftTheme
                val ui by s.ui.collectAsState()
                val found by s.nearby.rooms.collectAsState()
                val songs by library.state.collectAsState()
                val keeper = StatsKeeper.get(this)
                val stats by keeper.state.collectAsState()
                val training by trainer.state.collectAsState()
                val others by s.board.others.collectAsState()
                val shared by s.shared.state.collectAsState()
                val lists by library.playlists.collectAsState()
                val player by music.state.collectAsState()
                val streaming by spotify.state.collectAsState()
                val view = LocalView.current
                val buzz = remember(view) { { kind: Buzz -> if (haptics) ViewCompat.performHapticFeedback(view, kind.code) } }
                CompositionLocalProvider(LocalBuzz provides buzz, LocalArtwork provides library::artwork, LocalWaveform provides waveform::of) {
                    LiftApp(
                        music = MusicState(songs, lists, player, mustOpenSettings, streaming, inRoom = ui.active), musicActions = musicActions,
                        connect = connectState(ui, found, shared), room = roomActions, friendLevel = { s.friendLevel },
                        settings = settingsState(ui, songs, player.boostDb), options = settingsActions,
                        stats = stats, today = keeper.today, onClearStats = keeper::clear,
                        train = TrainState(training.log, training.restUntil, training.restSec, ui.active, others, training.log.score(name, weekStart()), opened, training.problem), training = trainActions,
                        notice = notice ?: shared.notice ?: player.problem ?: songs.problem,
                        onNoticeSeen = { notice = null; s.shared.clearNotice(); music.clearProblem(); library.clearProblem() },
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

    /** Wired earbuds deliver their button to the app on screen, including how long it is held. */
    @SuppressLint("RestrictedApi") // A false alarm: this is Android's own public method, which androidx only overrides.
    override fun dispatchKeyEvent(event: KeyEvent) = HeadsetButton.handle(event) || super.dispatchKeyEvent(event)

    override fun onStop() { service?.visible = false; StatsKeeper.get(this).saveNow(); super.onStop() }

    override fun onStart() {
        super.onStart()
        service?.visible = true
        spotify.refresh()
        batteryLimited = !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        // The permission may have been changed in Android's Settings meanwhile.
        if (library.allowed() != library.state.value.allowed) { mustOpenSettings = false; library.refresh() }
    }

    override fun onDestroy() { unbindService(connection); super.onDestroy() }

    private fun connectState(ui: UiState, found: List<FoundRoom>, shared: SharedState) = ConnectState(
        name = name, status = ui.status, active = ui.active, canRejoin = !ui.active && store.lastHost != null,
        inviteCode = ui.inviteCode, members = ui.members, onCall = ui.onCall, openMic = ui.openMic, holding = ui.holding,
        friendTalking = ui.friendTalking, muted = ui.muted, pushOnly = ui.pushOnly, hosting = ui.hosting, talking = ui.talking, friends = ui.friends,
        looking = looking, openToNearby = ui.openToNearby, requests = ui.requests, pairing = ui.pairing,
        // One room can be seen over Wi-Fi and Bluetooth at once. Wi-Fi is the better way in.
        nearby = found.filter { it.host != null }.sortedBy { it.overBluetooth }.distinctBy { it.tag.toList() }.map {
            NearbyRoom(it.key, it.host!!, it.rssi?.let { r -> "Bluetooth, " + if (r > -65) "strong signal" else if (r > -80) "good signal" else "weak signal" } ?: "On the same Wi-Fi")
        },
        delayMs = ui.members.mapNotNull { it.rttMs }.maxOrNull()?.let { it / 2 + (ui.stats?.bufferMs ?: 0) + AUDIO_PATH_MS }, elapsedSec = ui.elapsedSec, drops = ui.drops,
        lostPercent = ui.stats?.let { val total = it.framesPlayed + it.framesLost; if (total == 0L) null else it.framesLost * 100.0 / total },
        shared = SharedMusic(
            shared.listening, shared.view.current?.song?.title, songs = shared.view.items.size, preparing = shared.adding > 0,
            detail = shared.view.current?.let { "Song ${shared.view.index + 1} of ${shared.view.items.size}, added by ${service?.shared?.adder(it)}" } ?: "",
        ),
        microphone = RoomService.micName(ui.stats?.micType), output = RoomService.outputName(ui.stats?.outputType),
    )

    private fun settingsState(ui: UiState, songs: LibraryState, boost: Int) = SettingsState(
        theme = theme, palette = palette, style = style, mic = ui.mic, micGainDb = ui.micGainDb, friendsGainDb = ui.friendsGainDb,
        musicBoostDb = boost, musicBoostRange = MusicPlayer.BOOST, musicAllowed = songs.allowed, folders = songs.folders, loudness = ui.loudness, duck = ui.duck, talkingDb = ui.talkingDb,
        inRoom = ui.active, prefer5Ghz = prefer5Ghz, via = ui.via, batteryLimited = batteryLimited, version = BuildConfig.VERSION_NAME, messages = ui.log, haptics = haptics,
        voiceFilter = ui.voiceFilter, echoGuard = ui.echoGuard, earbudTalk = ui.earbudTalk, sharing = trainer.state.value.log.sharing,
    )

    /** Phones differ in which of Android's screens they have. */
    private fun open(intent: Intent) = orNotice { startActivity(intent) }

    private fun orNotice(go: () -> Unit) = try { go() } catch (_: ActivityNotFoundException) { notice = "This phone does not have that screen." }

    private fun appInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun allowMusicAccess() {
        if (mustOpenSettings) appInfo()
        else musicPermission.launch(MusicLibrary.PERMISSION)
    }

    private val sound by lazy { getSystemService(AudioManager::class.java) }

    private val musicActions = object : MusicActions {
        override fun allowMusic() = allowMusicAccess()
        override fun addFolder() = orNotice { pickFolder.launch(null) }
        override fun play(songs: List<Song>, index: Int) = music.play(songs, index)
        override fun shuffle(songs: List<Song>) { if (songs.isNotEmpty()) music.play(songs, songs.indices.random(), shuffle = true) }
        override fun playPause() = music.playPause()
        override fun next() = music.next()
        override fun previous() = music.previous()
        override fun seekTo(ms: Long) = music.seekTo(ms)
        override fun positionMs() = music.positionMs
        override fun durationMs() = music.durationMs
        override fun setShuffle(on: Boolean) = music.setShuffle(on)
        override fun setRepeat(repeat: Repeat) = music.setRepeat(repeat)
        override fun volume() = sound.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        override fun setVolume(volume: Float) =
            sound.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
        override fun playNext(song: Song) = music.playNext(song)
        override fun enqueue(song: Song) = music.enqueue(song)
        override fun playAt(index: Int) = music.playAt(index)
        override fun removeFromQueue(index: Int) = music.remove(index)
        override fun moveInQueue(index: Int, by: Int) = music.move(index, by)
        override fun connectSpotify() = open(spotify.accessIntent())
        override fun openAppInfo() = appInfo()
        override fun openSpotify() { spotify.openIntent()?.let(::open) }
        override fun spotifyPlayPause() = spotify.playPause()
        override fun spotifyNext() = spotify.next()
        override fun spotifyPrevious() = spotify.previous()
        override fun spotifyPositionMs() = spotify.positionMs
        override fun spotifySeek(ms: Long) = spotify.seekTo(ms)
        override fun playForEveryone(songs: List<Song>) { service?.shared?.add(songs) }
        override fun clearSharedQueue() { service?.shared?.clear() }
        override fun changePlaylists(change: (Playlists) -> Playlists) = library.changePlaylists(change)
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
        override fun mute(on: Boolean) { service?.setMuted(on) }
        override fun bigButton(open: Boolean) { service?.setPushOnly(open) }
        override fun setFriend(name: String, sound: FriendSound) { service?.setFriend(name, sound) }
        override fun look(on: Boolean) = if (on) withPermissions { this@MainActivity.look(true) } else this@MainActivity.look(false)
        override fun askToJoin(key: String) {
            val s = service ?: return
            s.nearby.rooms.value.firstOrNull { it.key == key }?.let { room -> s.askToJoin(room, ::join) }
        }
        override fun answerPairing(same: Boolean) { service?.answerPairing(same) }
        override fun answerRequest(id: Long, allow: Boolean) { service?.answerRequest(id, allow) }
        override fun openToNearby(on: Boolean) { service?.setOpenToNearby(on) }
        override fun listenAlong(on: Boolean) { service?.shared?.setListening(on) }
    }

    private val settingsActions = object : SettingsActions {
        override fun setTheme(mode: ThemeMode) { theme = mode; store.theme = mode }
        override fun setPalette(palette: Palette) { this@MainActivity.palette = palette; store.palette = palette }
        override fun setStyle(style: AppStyle) { this@MainActivity.style = style; store.style = style }
        override fun setMic(choice: MicChoice) { service?.setMic(choice) }
        override fun setFriendsGain(db: Int) { service?.setFriendsGain(db) }
        override fun setMusicBoost(db: Int) = music.setBoost(db)
        override fun allowMusic() = allowMusicAccess()
        override fun addFolder() = orNotice { pickFolder.launch(null) }
        override fun rescanFolders() = library.rescanFolders()
        override fun removeFolders() = library.removeFolders()
        override fun setMicGain(db: Int) { service?.setMicGain(db) }
        override fun setLoudness(settings: LoudnessSettings) { service?.setLoudness(settings) }
        override fun setDuck(settings: DuckSettings) { service?.setDuck(settings) }
        override fun setPrefer5Ghz(on: Boolean) { prefer5Ghz = on; store.prefer5Ghz = on }
        override fun setHaptics(on: Boolean) { haptics = on; store.haptics = on }
        override fun setVoiceFilter(on: Boolean) { service?.setVoiceFilter(on) }
        override fun setEchoGuard(on: Boolean) { service?.setEchoGuard(on) }
        override fun setSharing(on: Boolean) = trainer.change { it.copy(sharing = on) }
        override fun setEarbudTalk(on: Boolean) { service?.setEarbudTalk(on) }
        override fun setVia(via: Via) { service?.setVia(via) }
        override fun openBatterySettings() = open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        override fun shareMessages() {
            val ui = service?.ui?.value ?: return
            val text = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Lift Beats ${BuildConfig.VERSION_NAME}: ${ui.status}\n" + ui.log.joinToString("\n"))
            open(Intent.createChooser(text, "Share messages"))
        }
    }

    private companion object {
        /** One voice packet plus the usual time inside Android's microphone and speaker. */
        const val AUDIO_PATH_MS = 60
    }
}
