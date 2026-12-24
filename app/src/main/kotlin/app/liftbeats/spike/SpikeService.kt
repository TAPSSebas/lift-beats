package app.liftbeats.spike

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.liftbeats.link.CloseReason
import app.liftbeats.link.GuestSession
import app.liftbeats.link.HostSession
import app.liftbeats.link.Invite
import app.liftbeats.link.Member
import app.liftbeats.link.Session
import app.liftbeats.link.SessionListener
import app.liftbeats.link.SessionState
import app.liftbeats.link.VoiceFrame
import app.liftbeats.link.hostSocket
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessMeter
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import app.liftbeats.voice.VoiceEngine
import app.liftbeats.voice.VoiceStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class UiState(
    val status: String = "Not connected",
    val active: Boolean = false,
    val inviteCode: String? = null,
    val members: List<Member> = emptyList(),
    val stats: VoiceStats? = null,
    val elapsedSec: Long = 0,
    val drops: Int = 0,
    val openMic: Boolean = false,
    val holding: Boolean = false,
    val friendTalking: Boolean = false,
    val onCall: Boolean = false,
    val loudness: LoudnessSettings = LoudnessSettings(),
    val mic: MicChoice = MicChoice.EARBUDS,
    val talkingDb: Int? = null,
    val musicTitle: String? = null,
    val musicPlaying: Boolean = false,
    val musicRepeat: Boolean = true,
    val duck: DuckSettings = DuckSettings(),
    val micGainDb: Int = 0,
    /** A playback problem the user has not seen yet. */
    val problem: String? = null,
    val log: List<String> = emptyList(),
)

/** Keeps the connection, voice and music alive with the screen off. */
class SpikeService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@SpikeService }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()

    private lateinit var store: Store
    private lateinit var player: ExoPlayer
    private val meter = LoudnessMeter()
    private lateinit var audio: AudioManager
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifiLock: WifiManager.WifiLock
    private var link: WifiDirectLink? = null
    private var engine: VoiceEngine? = null
    private var job: Job? = null
    private var report: File? = null
    @Volatile private var session: Session? = null

    private val modeListener = AudioManager.OnModeChangedListener { mode ->
        // Our own earbud link uses MODE_IN_COMMUNICATION, so that one does not mean a phone call.
        val onCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_CALL_SCREENING
        if (onCall != _ui.value.onCall) {
            _ui.update { it.copy(onCall = onCall) }
            log(if (onCall) "Phone call: microphone paused" else "Call ended")
            applyTalk()
        }
    }

    override fun onBind(intent: Intent) = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        setLoudness(store.loudness)
        setMic(store.mic)
        _ui.update { it.copy(duck = store.duck, micGainDb = store.micGainDb) }
        audio = getSystemService(AudioManager::class.java)
        audio.addOnModeChangedListener(mainExecutor, modeListener)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "liftbeats:session")
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "liftbeats:session")
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { _ui.update { it.copy(musicPlaying = isPlaying) } }
            override fun onPlayerError(error: PlaybackException) {
                log("Cannot play this file: ${error.errorCodeName}")
                _ui.update { it.copy(problem = "This file cannot be played. It may be damaged or in a format this phone does not support.") }
                stopMusic()
            }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { player.seekTo(0); stopMusic() } }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Active session", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // Music alone must work without the microphone permission.
        val inRoom = _ui.value.active && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        startForeground(
            1,
            Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Lift Beats is active").setContentText(if (inRoom) "Tap to talk or leave" else "Music is playing").setContentIntent(open)
                .setOngoing(true).build(),
            if (!inRoom) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        stopIfIdle() // The action that started us may already be over, such as pausing the music.
        return START_NOT_STICKY
    }

    // --- Connection ---

    fun host() = begin { link ->
        val identity = store.identity
        while (true) {
            status("Creating network…")
            val invite = link.host(identity.invite)
            _ui.update { it.copy(inviteCode = invite.encode()) }
            val closed = CompletableDeferred<CloseReason?>()
            val s = withContext(Dispatchers.IO) {
                HostSession(hostSocket(identity.invite.port), identity, store.name, listener(closed))
            }
            runSession(s, link, null, closed)?.let { return@begin }
            _ui.update { it.copy(inviteCode = null) }
            log("Network disappeared; creating it again")
        }
    }

    fun join(invite: Invite) = begin { link ->
        store.lastHost = invite
        var failures = 0
        var everJoined = false
        while (true) {
            status(if (failures == 0) "Joining…" else "Trying again…")
            val joined = try {
                link.join(invite)
            } catch (e: LinkException) {
                // First attempt: tell the user now. Later ones: the host may simply be out of range.
                if (!everJoined || ++failures > 5) throw e
                log(e.message!!)
                delay(minOf(15_000L, 1_000L shl failures))
                continue
            }
            failures = 0
            everJoined = true
            log("Joined over ${joined.how}")
            val closed = CompletableDeferred<CloseReason?>()
            val s = withContext(Dispatchers.IO) {
                GuestSession(
                    joined.socket(), InetSocketAddress(joined.host, invite.port), invite, store.name, listener(closed),
                    guestId = store.guestId,
                )
            }
            runSession(s, link, joined, closed)?.let { reason ->
                log(
                    when (reason) {
                        CloseReason.HOST_LEFT -> "The host ended the session"
                        CloseReason.FULL -> "The group is full"
                        CloseReason.TIMED_OUT -> "No answer from the host for 2 minutes"
                        CloseReason.LOCAL -> "You left"
                    },
                )
                return@begin
            }
            log("Link lost; joining again")
        }
    }

    fun leave() { job?.cancel() }

    /** Runs until the session closes (returns why) or the Wi-Fi link itself disappears (returns null). */
    private suspend fun runSession(
        s: Session, link: WifiDirectLink, joined: Joined?, closed: CompletableDeferred<CloseReason?>,
    ): CloseReason? {
        session = s
        s.start()
        if (!wifiLock.isHeld) wifiLock.acquire() // Only now: low-latency mode can hold back the scans that joining needs.
        val watcher = scope.launch {
            var missing = 0
            while (true) {
                delay(2_000)
                missing = if (link.isUp(joined)) 0 else missing + 1
                if (missing >= 2) { closed.complete(null); break }
            }
        }
        try {
            return closed.await()
        } finally {
            watcher.cancel()
            session = null
            withContext(NonCancellable + Dispatchers.IO) { s.close() } // Sends goodbye, so not on the main thread.
        }
    }

    private fun begin(block: suspend (WifiDirectLink) -> Unit) {
        if (job?.isActive == true) return
        _ui.update {
            it.copy(
                active = true, stats = null, elapsedSec = 0, drops = 0, friendTalking = false, log = emptyList(),
                inviteCode = null, members = emptyList(), openMic = false, holding = false,
            )
        }
        job = scope.launch {
            var ended = "Not connected"
            val ticker = launch { reportLoop() }
            val levels = launch {
                while (true) { delay(100); _ui.update { it.copy(talkingDb = meter.levelDb) } }
            }
            try {
                startReport()
                wake.acquire(4 * 60 * 60 * 1000L)
                val l = WifiDirectLink(this@SpikeService, ::log, ::status, store.prefer5Ghz).also { link = it }
                log(l.describe())
                engine = VoiceEngine(
                    this@SpikeService,
                    send = { seq, last, opus -> session?.sendVoice(seq, last, opus) },
                    onSomeoneTalking = { talking -> scope.launch { setFriendTalking(talking) } },
                    onError = ::log,
                    // Music must follow the earbuds onto the call-style link, or it could jump to the loudspeaker.
                    onRoute = { device -> scope.launch { routeMusic(device) } },
                    meter = meter,
                ).also { it.micChoice = store.mic; it.micGainDb = store.micGainDb; it.start() }
                block(l)
            } catch (e: LinkException) {
                ended = e.message!!
                log(ended)
            } catch (e: IOException) {
                ended = "Network error: ${e.message}"
                log(ended)
            } catch (e: CancellationException) {
                log("Left")
                throw e
            } finally {
                ticker.cancel()
                levels.cancel()
                engine?.stop()
                engine = null
                routeMusic(null)
                setFriendTalking(false)
                withContext(NonCancellable) { link?.clear() }
                link?.release()
                link = null
                if (wifiLock.isHeld) wifiLock.release()
                if (wake.isHeld) wake.release()
                _ui.update {
                    it.copy(active = false, status = ended, members = emptyList(), inviteCode = null, talkingDb = null, openMic = false, holding = false)
                }
                stopIfIdle()
            }
        }
    }

    private fun listener(closed: CompletableDeferred<CloseReason?>) = object : SessionListener {
        override fun onState(state: SessionState, reason: CloseReason?) {
            scope.launch {
                when (state) {
                    SessionState.CONNECTING -> status("Contacting host…")
                    SessionState.CONNECTED -> status(if (_ui.value.inviteCode != null) "Room open" else "Connected")
                    SessionState.RECONNECTING -> { _ui.update { it.copy(drops = it.drops + 1) }; status("Reconnecting…") }
                    SessionState.CLOSED -> Unit
                }
            }
            if (state == SessionState.CLOSED) closed.complete(reason)
        }
        override fun onMembers(members: List<Member>) { _ui.update { it.copy(members = members) } }
        override fun onVoice(frame: VoiceFrame) { engine?.onVoice(frame) }
    }

    // --- Talking ---

    fun setOpenMic(on: Boolean) { _ui.update { it.copy(openMic = on) }; applyTalk() }
    fun setHolding(on: Boolean) { _ui.update { it.copy(holding = on) }; applyTalk() }

    fun setMic(choice: MicChoice) {
        store.mic = choice
        engine?.micChoice = choice
        _ui.update { it.copy(mic = choice) }
    }

    fun setMicGain(db: Int) {
        store.micGainDb = db
        engine?.micGainDb = db
        _ui.update { it.copy(micGainDb = db) }
    }

    fun setLoudness(s: LoudnessSettings) {
        meter.settings = s
        store.loudness = s
        _ui.update { it.copy(loudness = s) }
    }

    private fun applyTalk() { with(_ui.value) { engine?.setTalking(active && !onCall && (openMic || holding)) } }

    private fun setFriendTalking(talking: Boolean) {
        _ui.update { it.copy(friendTalking = talking) }
        applyDuck()
    }

    /** Read on every screen frame, so it is not part of [UiState]. */
    val friendLevel get() = engine?.friendLevel ?: 0f

    fun setDuck(d: DuckSettings) {
        store.duck = d
        _ui.update { it.copy(duck = d) }
        applyDuck() // Heard at once, even if a friend is talking right now.
    }

    private fun applyDuck() { with(_ui.value) { player.volume = if (friendTalking) duck.volume else 1f } }

    // --- Music ---

    fun playMusic(uri: Uri, title: String) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
        _ui.update { it.copy(musicTitle = title) }
    }

    @OptIn(UnstableApi::class) // Media3 may still change this call; it is used only here.
    private fun routeMusic(device: AudioDeviceInfo?) = player.setPreferredAudioDevice(device)

    fun toggleMusic() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare() // After a file that failed.
            player.play()
        }
        stopIfIdle()
    }

    private fun stopMusic() { player.pause(); stopIfIdle() }

    fun seekMusic(ms: Long) = player.seekTo(ms)
    val musicPositionMs get() = player.currentPosition
    val musicDurationMs get() = player.duration.coerceAtLeast(0) // Unknown is negative.

    fun setRepeat(on: Boolean) {
        player.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        _ui.update { it.copy(musicRepeat = on) }
    }

    fun clearProblem() { _ui.update { it.copy(problem = null) } }

    private fun stopIfIdle() {
        if (_ui.value.active || player.playWhenReady) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- Evidence for the test ---

    private fun startReport() {
        val dir = File(getExternalFilesDir(null), "reports").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        report = File(dir, "session-$stamp.csv").also {
            it.writeText("time,seconds,status,friends,rtt_ms,played,lost,buffer_ms,output,music,mic,mic_used,talking_db,screen_on,drops\n")
        }
    }

    private suspend fun reportLoop() {
        val power = getSystemService(PowerManager::class.java)
        val started = System.nanoTime()
        while (true) {
            delay(1_000)
            val stats = engine?.stats()
            _ui.update { it.copy(stats = stats, elapsedSec = (System.nanoTime() - started) / 1_000_000_000) }
            val u = _ui.value
            val row = listOf(
                LocalTime.now().format(CLOCK), u.elapsedSec, u.status, u.members.size,
                u.members.mapNotNull { it.rttMs }.maxOrNull() ?: "", stats?.framesPlayed ?: 0, stats?.framesLost ?: 0,
                stats?.bufferMs ?: 0, outputName(stats?.outputType), u.musicPlaying, u.openMic || u.holding,
                micName(stats?.micType),
                meter.levelDb ?: "",
                power.isInteractive, u.drops,
            ).joinToString(",")
            write("$row\n")
        }
    }

    private suspend fun write(text: String) {
        val f = report ?: return
        withContext(Dispatchers.IO) { runCatching { f.appendText(text) } }
    }

    private fun status(text: String) { _ui.update { it.copy(status = text) } }

    private fun log(text: String) {
        val line = "${LocalTime.now().format(CLOCK)}  $text"
        _ui.update { it.copy(log = (it.log + line).takeLast(30)) }
        scope.launch { write("# $line\n") }
    }

    override fun onDestroy() {
        audio.removeOnModeChangedListener(modeListener)
        scope.cancel()
        player.release()
        super.onDestroy()
    }

    companion object {
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
        private const val CHANNEL = "session"

        fun start(context: Context) { context.startForegroundService(Intent(context, SpikeService::class.java)) }

        fun micName(type: Int?) = when (type) {
            null -> "off"
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Earbuds"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> "Wired headset"
            else -> "Type $type"
        }

        fun outputName(type: Int?) = when (type) {
            null -> "none"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth full quality"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth CALL quality"
            AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE Audio"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Loudspeaker"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET -> "Wired"
            else -> "Type $type"
        }
    }
}
