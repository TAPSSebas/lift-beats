package app.liftbeats.spike

import app.liftbeats.train.weekStart
import app.liftbeats.voice.ButtonTalk
import app.liftbeats.player.HeadsetButton
import android.media.session.PlaybackState
import android.media.session.MediaSession
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.PowerManager
import android.os.SystemClock
import app.liftbeats.connect.FriendSound
import app.liftbeats.connect.Pairing
import app.liftbeats.link.JoinRequest
import app.liftbeats.link.LinkSession
import app.liftbeats.link.MultiLink
import app.liftbeats.link.PacketLink
import app.liftbeats.link.PairingGuest
import app.liftbeats.link.PairingResult
import app.liftbeats.link.UdpLink
import app.liftbeats.settings.Via
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runInterruptible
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
import app.liftbeats.player.MusicPlayer
import app.liftbeats.player.Spotify
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessMeter
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import app.liftbeats.voice.Talk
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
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
    /** The full-screen button is open: an open microphone waits, and only touching the screen talks. */
    val pushOnly: Boolean = false,
    val voiceFilter: Boolean = true,
    val echoGuard: Boolean = true,
    val earbudTalk: Boolean = false,
    /** Friends who can be heard right now. */
    val talking: Set<Int> = emptySet(),
    val hosting: Boolean = false,
    val muted: Boolean = false,
    val requests: List<JoinRequest> = emptyList(),
    val pairing: Pairing? = null,
    val via: Via = Via.AUTO,
    val openToNearby: Boolean = true,
    val friends: Map<String, FriendSound> = emptyMap(),
    val onCall: Boolean = false,
    val loudness: LoudnessSettings = LoudnessSettings(),
    val mic: MicChoice = MicChoice.AUTO,
    val talkingDb: Int? = null,
    val duck: DuckSettings = DuckSettings(),
    val micGainDb: Int = 0,
    val friendsGainDb: Int = 0,
    val log: List<String> = emptyList(),
) {
    val friendTalking get() = talking.isNotEmpty()
    val micLive get() = active && !onCall && if (openMic && !pushOnly) !muted || holding else holding
}

/** Keeps the connection and voice alive with the screen off. Music has its own service. */
class RoomService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@RoomService }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()

    private lateinit var store: Store
    private lateinit var music: MusicPlayer
    private lateinit var spotify: Spotify
    lateinit var shared: SharedQueue; private set
    private val meter = LoudnessMeter()
    private lateinit var audio: AudioManager
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifiLock: WifiManager.WifiLock
    private var link: WifiDirectLink? = null
    lateinit var nearby: Nearby; private set
    private var pairJob: Job? = null
    private var pairGuest: PairingGuest? = null
    private var hosted: HostSession? = null
    private val rows = StringBuilder()
    /** Set by the activity. Fast updates only run while someone can see them. */
    @Volatile var visible = false
    private var engine: VoiceEngine? = null
    private val button = ButtonTalk()
    private var buttonSession: MediaSession? = null
    private var buttonWatch: Job? = null
    private var job: Job? = null
    private var report: File? = null
    @Volatile private var session: Session? = null
    /** Friends' numbers. This phone's own are only sent while the user shares them. */
    val board by lazy {
        RoomBoard(scope) { Trainer.get(this).state.value.log.let { if (it.sharing) it.score(store.name, weekStart()) else null } }
    }

    private val modeListener = AudioManager.OnModeChangedListener { mode ->
        // Our own earbud link uses MODE_IN_COMMUNICATION, so that one does not mean a phone call.
        val onCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_CALL_SCREENING
        if (onCall != _ui.value.onCall) {
            _ui.update { it.copy(onCall = onCall) }
            log(if (onCall) "Phone call: microphone paused" else "Call ended")
            applyTalk()
            tellStatus()
        }
    }

    override fun onBind(intent: Intent) = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        setLoudness(store.loudness)
        setMic(store.mic)
        _ui.update { it.copy(duck = store.duck, micGainDb = store.micGainDb, friendsGainDb = store.friendsGainDb) }
        _ui.update { it.copy(voiceFilter = store.voiceFilter, echoGuard = store.echoGuard, earbudTalk = store.earbudTalk) }
        _ui.update { it.copy(via = store.via, openToNearby = store.openToNearby) }
        nearby = Nearby(this, ::log)
        audio = getSystemService(AudioManager::class.java)
        audio.addOnModeChangedListener(mainExecutor, modeListener)
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "liftbeats:session")
            .apply { setReferenceCounted(false) } // One release must be enough, however often it was renewed.
        wifiLock = getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "liftbeats:session")
        music = MusicPlayer.get(this)
        spotify = Spotify.get(this).also { it.refresh() }
        shared = SharedQueue(this, scope, music)
        scope.launch {
            combine(music.state, spotify.state) { _, _ -> anyMusic() }.distinctUntilChanged().collect { engine?.musicPlaying = it; applyDuck() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            MUTE -> { setMuted(!_ui.value.muted); return START_NOT_STICKY }
            LEAVE -> { leave(); return START_NOT_STICKY }
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Active room", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(REQUESTS, "People who want to join", NotificationManager.IMPORTANCE_HIGH))
        startForeground(
            1, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        stopIfIdle() // The action that started us may already be over, such as a failed join.
        return START_NOT_STICKY
    }

    private fun openApp() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun button(title: String, action: String): Notification.Action {
        val intent = PendingIntent.getService(this, 0, Intent(this, RoomService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, title, intent).build()
    }

    private fun notification(): Notification {
        val u = _ui.value
        val text = when {
            u.onCall -> "Microphone paused during your call"
            u.openMic -> if (u.muted) "You are muted" else "Your microphone is on"
            else -> "Hold the button in the app to talk"
        }
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Lift Beats room").setContentText(text).setContentIntent(openApp()).setOngoing(true)
            .apply { if (u.openMic) addAction(button(if (u.muted) "Unmute" else "Mute", MUTE)) }
            .addAction(button("Leave", LEAVE)).build()
    }

    private fun refreshNotification() { if (_ui.value.active) getSystemService(NotificationManager::class.java).notify(1, notification()) }

    // --- Connection ---

    fun host() = begin { link ->
        val identity = store.identity
        val via = store.via
        val multi = MultiLink()
        val closed = CompletableDeferred<CloseReason?>()
        val s = HostSession(multi, identity, store.name, listener(closed))
        try {
            _ui.update { it.copy(hosting = true) }
            val bluetooth = via != Via.WIFI && nearby.acceptBluetooth(multi::add)
            if (via == Via.BLUETOOTH && !bluetooth) throw LinkException("Bluetooth is off or not available. Turn it on and try again.")
            var invite = identity.invite
            var wifi = false
            if (via != Via.BLUETOOTH) {
                status("Creating network…")
                try {
                    invite = link.host(identity.invite)
                    wifi = true
                } catch (e: LinkException) {
                    if (!bluetooth) throw e
                    log("${e.message} Friends can still join over Bluetooth")
                }
            }
            multi.add(UdpLink(withContext(Dispatchers.IO) { hostSocket(identity.invite.port) }))
            s.currentInvite = invite
            _ui.update { it.copy(inviteCode = invite.encode()) }
            hosted = s
            board.open(true) { data, to -> s.sendApp(data, to) }
            shared.openAsHost({ store.name }, s::guestNames) { to, data, bulk -> s.sendApp(data, to, bulk) }
            coroutineScope {
                val announcing = launch {
                    // Repeated because the public tag changes every hour.
                    combine(_ui.map { it.openToNearby }.distinctUntilChanged(), flow { while (true) { emit(Unit); delay(ANNOUNCE_MS) } }) { open, _ -> open }
                        .collect { open -> nearby.announce(Announcement(s.currentInvite, store.name.takeIf { open }, wifi, identity.invite.port)) }
                }
                val watching = launch {
                    var missing = 0
                    while (wifi) {
                        delay(2_000)
                        missing = if (link.isUp(null)) 0 else missing + 1
                        if (missing < 2) continue
                        log("Network disappeared; creating it again")
                        // The room itself goes on, so Bluetooth friends notice nothing.
                        try {
                            val again = link.host(identity.invite)
                            s.currentInvite = again
                            _ui.update { it.copy(inviteCode = again.encode()) }
                            missing = 0
                        } catch (e: LinkException) {
                            log(e.message!!)
                            delay(10_000)
                        }
                    }
                }
                runSession(s, closed) { true }
                announcing.cancel()
                watching.cancel()
            }
        } finally {
            hosted = null
            nearby.stopAnnouncing()
            thread(name = "lift-close") { multi.close() }
        }
    }

    /** An open path to the host. [up] tells whether the network below it still exists. */
    private class Path(val packets: PacketLink, val host: Any, val how: String, val up: suspend () -> Boolean = { true })

    /** Tries the best route first. Throws the most useful explanation when none works. */
    private suspend fun findPath(invite: Invite, link: WifiDirectLink, skipLan: Boolean): Path {
        val via = store.via
        val bluetooth = via != Via.WIFI && nearby.bluetoothReady
        if (via == Via.BLUETOOTH && !bluetooth) throw LinkException("Bluetooth is off or not available. Turn it on and try again.")
        val lan = via != Via.BLUETOOTH && !skipLan
        val seen = if (lan || bluetooth) nearby.find(invite, if (via == Via.BLUETOOTH) 15_000 else 2_500, wifi = lan, bluetooth = bluetooth) else null
        suspend fun over(room: FoundRoom, how: String) = nearby.open(room).let { (packets, host) -> Path(packets, host, how) }
        if (seen != null && !seen.overBluetooth) return over(seen, "the same Wi-Fi network")
        if (via == Via.BLUETOOTH) return over(seen ?: throw LinkException("The room was not found over Bluetooth. Move closer and check that it is still open."), "Bluetooth")
        // The host says it has no Wi-Fi, so do not spend a minute looking for it.
        if (seen != null && !seen.hasWifi) return over(seen, "Bluetooth")
        try {
            val joined = link.join(invite)
            return Path(UdpLink(withContext(Dispatchers.IO) { joined.socket() }), InetSocketAddress(joined.host, invite.port), joined.how) { link.isUp(joined) }
        } catch (e: LinkException) {
            if (!bluetooth) throw e
            log("${e.message} Trying Bluetooth")
            status("Trying Bluetooth…")
            link.clear()
            val room = nearby.find(invite, 10_000, wifi = false) ?: throw e
            return over(room, "Bluetooth")
        }
    }

    fun join(invite: Invite) = begin { link ->
        store.lastHost = invite
        // Outlives a lost connection, so the queue goes on where it was.
        board.open(false) { data, _ -> session?.sendApp(data) }
        shared.openAsGuest { _, data, bulk -> session?.sendApp(data, bulk = bulk) }
        var failures = 0
        var everJoined = false
        var skipLan = false
        var lostAt = 0L
        while (true) {
            status(if (everJoined) "Reconnecting…" else "Joining…")
            val path = try {
                findPath(invite, link, skipLan)
            } catch (e: LinkException) {
                // First attempt: tell the user now. Later ones: the host may simply be out of range.
                if (!everJoined || SystemClock.elapsedRealtime() - lostAt > GIVE_UP_MS) throw e
                log(e.message!!)
                delay(minOf(15_000L, 1_000L shl minOf(++failures, 4)))
                continue
            }
            failures = 0
            log("Found the host over ${path.how}")
            val closed = CompletableDeferred<CloseReason?>()
            val s = GuestSession(path.packets, path.host, invite, store.name, listener(closed), guestId = store.guestId)
            val lan = path.how.startsWith("the same")
            // Some routers keep phones apart. Then another route has to be found.
            val impatient = if (lan) scope.launch { delay(6_000); if (_ui.value.members.isEmpty()) { skipLan = true; log("The router blocks phone-to-phone contact"); closed.complete(null) } } else null
            val reason = try { runSession(s, closed, path.up) } finally { impatient?.cancel() }
            if (reason != null) {
                log(
                    when (reason) {
                        CloseReason.HOST_LEFT -> "The host ended the session"
                        CloseReason.FULL -> "The group is full"
                        CloseReason.TIMED_OUT -> "No answer from the host for 2 minutes"
                        CloseReason.LOCAL -> "You left"
                    },
                )
                if (reason == CloseReason.FULL) throw LinkException("That room is full. Five people is the maximum.")
                if (reason == CloseReason.HOST_LEFT) throw LinkException("The host ended the room.")
                if (reason == CloseReason.TIMED_OUT) throw LinkException("Lost contact with the host. Move closer and choose Rejoin.")
                return@begin
            }
            if (!skipLan || everJoined) { everJoined = true; _ui.update { it.copy(drops = it.drops + 1) } }
            lostAt = SystemClock.elapsedRealtime()
            _ui.update { it.copy(members = emptyList()) }
            log("Link lost; joining again")
        }
    }

    fun leave() { job?.cancel() }

    /** Runs until the session closes (returns why) or the link below it disappears (returns null). */
    private suspend fun runSession(s: LinkSession, closed: CompletableDeferred<CloseReason?>, up: suspend () -> Boolean): CloseReason? {
        session = s
        s.start()
        tellStatus()
        if (!wifiLock.isHeld) wifiLock.acquire() // Only now: low-latency mode can hold back the scans that joining needs.
        val watcher = scope.launch {
            var missing = 0
            while (true) {
                delay(1_000)
                missing = if (up()) 0 else missing + 1
                if (missing >= 3 || !s.linkOpen) { closed.complete(null); break }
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

    // --- Nearby rooms ---

    fun lookForRooms(on: Boolean) {
        if (on && !_ui.value.active) nearby.look(store.via != Via.BLUETOOTH, store.via != Via.WIFI) else if (!on && !_ui.value.active) nearby.stopLooking()
    }

    /** Asks the host of [room] for an invite. Both people compare the code before anything is shared. */
    fun askToJoin(room: FoundRoom, onInvite: (Invite) -> Unit) {
        if (pairJob?.isActive == true || _ui.value.active) return
        _ui.update { it.copy(pairing = Pairing(room.host ?: "the host", null, false)) }
        pairJob = scope.launch {
            var problem: String? = null
            var invite: Invite? = null
            try {
                val (packets, host) = nearby.open(room)
                try {
                    val guest = PairingGuest(packets, host, store.name) { name, code ->
                        _ui.update { u -> u.copy(pairing = u.pairing?.copy(host = name, code = code)) }
                    }
                    pairGuest = guest
                    when (val answer = runInterruptible(Dispatchers.IO) { guest.run() }) {
                        is PairingResult.Joined -> invite = answer.invite
                        PairingResult.Refused -> problem = "The host did not let you in."
                        PairingResult.NoAnswer -> problem = "The host did not answer. Ask them to look at their phone."
                        PairingResult.Cancelled -> Unit
                    }
                } finally { withContext(NonCancellable + Dispatchers.IO) { packets.close() } }
            } catch (e: LinkException) {
                problem = e.message
            } catch (e: IOException) {
                problem = "Could not contact the host: ${e.message}"
            } finally {
                pairGuest = null
                _ui.update { it.copy(pairing = null) }
            }
            problem?.let(::status)
            invite?.let(onInvite)
        }
    }

    fun answerPairing(same: Boolean) {
        if (same) { pairGuest?.confirm(); _ui.update { it.copy(pairing = it.pairing?.copy(confirmed = true)) } }
        else { pairGuest?.cancel(); pairJob?.cancel() }
    }

    fun answerRequest(id: Long, allow: Boolean) {
        val s = hosted ?: return
        scope.launch(Dispatchers.IO) { s.answer(id, allow) }
    }

    private fun showRequests(requests: List<JoinRequest>) {
        val new = requests.firstOrNull { r -> _ui.value.requests.none { it.id == r.id } }
        _ui.update { it.copy(requests = requests) }
        val manager = getSystemService(NotificationManager::class.java)
        if (requests.isEmpty()) manager.cancel(2)
        else if (new != null && !visible) manager.notify(
            2,
            Notification.Builder(this, REQUESTS).setSmallIcon(R.drawable.ic_notification).setContentTitle("${new.name} wants to join")
                .setContentText("Tap to compare the code").setContentIntent(openApp()).setAutoCancel(true).build(),
        )
    }

    fun setVia(via: Via) { store.via = via; _ui.update { it.copy(via = via) } }
    fun setOpenToNearby(on: Boolean) {
        store.openToNearby = on
        hosted?.welcomesStrangers = on
        _ui.update { it.copy(openToNearby = on) }
    }

    private fun begin(block: suspend (WifiDirectLink) -> Unit) {
        if (job?.isActive == true) return
        _ui.update {
            it.copy(
                active = true, stats = null, elapsedSec = 0, drops = 0, talking = emptySet(), hosting = false,
                // A microphone that stays open starts muted, so nobody is heard by surprise.
                muted = store.openMic, log = emptyList(),
                inviteCode = null, members = emptyList(), openMic = store.openMic, holding = false, pushOnly = false,
            )
        }
        nearby.stopLooking()
        applyTalk()
        job = scope.launch {
            var ended = "Not connected"
            val ticker = launch { reportLoop() }
            val levels = launch {
                while (true) { delay(if (visible) 100 else 1_000); if (visible) _ui.update { it.copy(talkingDb = meter.levelDb) } }
            }
            try {
                startReport()
                awakeUntil = 0
                wake.acquire(WAKE_MS)
                val l = WifiDirectLink(this@RoomService, ::log, ::status, store.prefer5Ghz).also { link = it }
                log(l.describe())
                engine = VoiceEngine(
                    this@RoomService,
                    send = { seq, last, opus -> session?.sendVoice(seq, last, opus) },
                    onTalking = { ids -> scope.launch { setFriendsTalking(ids) } },
                    onError = ::log,
                    // Music must follow the earbuds onto the call-style link, or it could jump to the loudspeaker.
                    onRoute = { device -> scope.launch { music.setOutput(device) } },
                    meter = meter,
                ).also { it.micChoice = store.mic; it.micGainDb = store.micGainDb; it.friendsGainDb = store.friendsGainDb; it.musicPlaying = anyMusic()
                    it.voicesOnly = store.voiceFilter; it.echoGuard = store.echoGuard; it.start()
                }
                applyButton()
                applyTalk()
                block(l)
            } catch (e: LinkException) {
                ended = e.message!!
                log(ended)
            } catch (e: IOException) {
                ended = "Network error: ${e.message}"
                log(ended)
            } catch (e: CancellationException) {
                log("Left")
                status("Leaving…")
                throw e
            } finally {
                ticker.cancel()
                levels.cancel()
                engine?.stop()
                engine = null
                closeButton()
                shared.close()
                board.close()
                StatsKeeper.get(this@RoomService).saveNow()
                music.setOutput(null)
                setFriendsTalking(emptySet())
                // Leaving cancels this coroutine, so anything that waits must be protected or the rest is skipped.
                withContext(NonCancellable) { write(rows.toString()); rows.clear(); link?.clear() }
                link?.release()
                link = null
                if (wifiLock.isHeld) wifiLock.release()
                if (wake.isHeld) wake.release()
                _ui.update {
                    it.copy(active = false, status = withoutAddresses(ended), members = emptyList(), inviteCode = null, talkingDb = null, openMic = false, holding = false, pushOnly = false, hosting = false, requests = emptyList())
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
                if (state == SessionState.CONNECTED) tellStatus()
            }
            if (state == SessionState.CLOSED) closed.complete(reason)
        }
        override fun onMembers(members: List<Member>) { scope.launch { _ui.update { it.copy(members = members) }; applyFriends(members) } }
        override fun onJoinRequests(requests: List<JoinRequest>) { scope.launch { showRequests(requests) } }
        override fun onVoice(frame: VoiceFrame) { engine?.onVoice(frame) }
        override fun onApp(from: String?, data: ByteArray) { if (!board.onMessage(from, data)) shared.onMessage(from, data) }
    }

    // --- Talking ---

    fun setOpenMic(on: Boolean) { store.openMic = on; _ui.update { it.copy(openMic = on, muted = false) }; applyTalk(); tellStatus() }
    fun setMuted(on: Boolean) { _ui.update { it.copy(muted = on) }; applyTalk(); tellStatus() }

    /** Lets friends see why this person is quiet. */
    private fun tellStatus() {
        val u = _ui.value
        val s = session
        if (s != null) scope.launch(Dispatchers.IO) { s.setStatus(u.openMic && u.muted && !u.pushOnly, u.onCall) }
        refreshNotification()
    }

    fun setFriend(name: String, sound: FriendSound) {
        _ui.update { it.copy(friends = it.friends + (name to sound)) }
        applyFriends(_ui.value.members)
    }

    /** By name, because a friend can come back with another number. */
    private fun applyFriends(members: List<Member>) {
        val e = engine ?: return
        members.forEach { m -> (_ui.value.friends[m.name] ?: FriendSound()).let { e.setFriend(m.id, it.gainDb, it.muted) } }
    }
    fun setHolding(on: Boolean) { _ui.update { it.copy(holding = on) }; applyTalk() }

    fun setPushOnly(on: Boolean) { button.stop(); _ui.update { it.copy(pushOnly = on, holding = false) }; applyTalk(); tellStatus() }

    fun setVoiceFilter(on: Boolean) { store.voiceFilter = on; engine?.voicesOnly = on; _ui.update { it.copy(voiceFilter = on) } }
    fun setEchoGuard(on: Boolean) { store.echoGuard = on; engine?.echoGuard = on; _ui.update { it.copy(echoGuard = on) } }
    fun setEarbudTalk(on: Boolean) { store.earbudTalk = on; _ui.update { it.copy(earbudTalk = on) }; applyButton() }

    /**
     * Takes the earbud button from the music while a room is open. Android offers it to whichever app last
     * made sound, so this service needs a media session of its own for when no song was played yet.
     */
    private fun applyButton() {
        if (!_ui.value.active || !store.earbudTalk) return closeButton()
        HeadsetButton.talk = ::onEarbud
        if (buttonSession == null) buttonSession = MediaSession(this, "liftbeats-talk").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(intent: Intent) = HeadsetButton.handle(intent) || super.onMediaButtonEvent(intent)
            })
            setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE).setState(PlaybackState.STATE_PAUSED, 0, 0f).build())
            isActive = true
        }
    }

    private fun closeButton() {
        HeadsetButton.talk = null
        buttonWatch?.cancel()
        if (button.talking) { button.stop(); setHolding(false) }
        buttonSession?.release()
        buttonSession = null
    }

    private fun onEarbud(down: Boolean) {
        val u = _ui.value
        if (u.openMic && !u.pushOnly) { if (down) { setMuted(!u.muted); engine?.cue(!_ui.value.muted) }; return }
        val before = button.talking
        button.onButton(down, SystemClock.elapsedRealtime())
        if (button.talking != before) { setHolding(button.talking); engine?.cue(button.talking) } else applyTalk()
        buttonWatch?.cancel()
        // Without a finger on it, a forgotten microphone has to close by itself.
        if (button.latched) buttonWatch = scope.launch {
            var quiet = 0
            repeat(MAX_LATCHED_SEC) {
                delay(1_000)
                quiet = if (engine?.sending == true) 0 else quiet + 1
                if (quiet >= QUIET_LATCHED_SEC) return@launch endLatched()
            }
            endLatched()
        }
    }

    private fun endLatched() { button.stop(); setHolding(false); engine?.cue(false) }

    fun setMic(choice: MicChoice) {
        store.mic = choice
        engine?.micChoice = choice
        _ui.update { it.copy(mic = choice) }
    }

    fun setFriendsGain(db: Int) {
        store.friendsGainDb = db
        engine?.friendsGainDb = db
        _ui.update { it.copy(friendsGainDb = db) }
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

    private fun applyTalk() { with(_ui.value) { engine?.setTalking(micLive, skipSilence = openMic && !pushOnly || button.latched) }; applyDuck() }

    private fun setFriendsTalking(ids: Set<Int>) {
        _ui.update { it.copy(talking = ids) }
        applyDuck()
    }

    /** Read on every screen frame, so it is not part of [UiState]. */
    val friendLevel get() = engine?.friendLevel ?: 0f

    fun setDuck(d: DuckSettings) {
        store.duck = d
        _ui.update { it.copy(duck = d) }
        applyDuck() // Heard at once, even if a friend is talking right now.
    }

    private fun anyMusic() = music.state.value.playing || spotify.state.value.playing

    private fun applyDuck() {
        with(_ui.value) {
            // On the loudspeaker the microphone would pick up the music and send it to friends.
            val spills = holding && micLive && engine?.stats()?.outputType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            music.setDuck(if (friendTalking || spills) duck.volume else 1f)
            spotify.lower(duck.enabled && (friendTalking || spills))
        }
    }

    private fun stopIfIdle() {
        if (_ui.value.active) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- Evidence for the test ---

    private fun startReport() {
        if (!BuildConfig.DEBUG) return // Only test versions keep a file of measurements.
        val dir = File(getExternalFilesDir(null), "reports").apply { mkdirs() }
        dir.listFiles()?.sortedBy { it.name }?.dropLast(KEEP_REPORTS)?.forEach { it.delete() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        report = File(dir, "session-$stamp.csv").also {
            it.writeText("time,seconds,status,friends,rtt_ms,played,lost,buffer_ms,output,music,mic,mic_used,talking_db,screen_on,drops\n")
        }
    }

    private suspend fun reportLoop() {
        val power = getSystemService(PowerManager::class.java)
        val started = System.nanoTime()
        val keeper = StatsKeeper.get(this)
        keeper.roomOpened()
        var last = started / 1_000_000
        while (true) {
            delay(1_000)
            val stats = engine?.stats()
            val now = System.nanoTime() / 1_000_000
            keeper.inRoom(now - last, engine?.tally?.take() ?: Talk(), if (_ui.value.friendTalking) now - last else 0)
            last = now
            _ui.update { it.copy(stats = stats, elapsedSec = (System.nanoTime() - started) / 1_000_000_000) }
            val u = _ui.value
            if (report == null) { keepAwake(u.elapsedSec); continue }
            val row = listOf(
                LocalTime.now().format(CLOCK), u.elapsedSec, u.status, u.members.size,
                u.members.mapNotNull { it.rttMs }.maxOrNull() ?: "", stats?.framesPlayed ?: 0, stats?.framesLost ?: 0,
                stats?.bufferMs ?: 0, outputName(stats?.outputType), anyMusic(), u.openMic || u.holding,
                micName(stats?.micType),
                meter.levelDb ?: "",
                power.isInteractive, u.drops,
            ).joinToString(",")
            rows.append(row).append('\n')
            // Written in batches, so the storage can sleep in between.
            if (u.elapsedSec % 15 == 0L) { write(rows.toString()); rows.clear() }
            keepAwake(u.elapsedSec)
        }
    }

    private var awakeUntil = 0L
    private fun keepAwake(sec: Long) { if (sec >= awakeUntil) { awakeUntil = sec + 3600; wake.acquire(WAKE_MS) } }

    private suspend fun write(text: String) {
        val f = report ?: return
        withContext(Dispatchers.IO) { runCatching { f.appendText(text) } }
    }

    private fun status(text: String) { _ui.update { it.copy(status = withoutAddresses(text)) } }

    private fun log(text: String) {
        val line = "${LocalTime.now().format(CLOCK)}  ${withoutAddresses(text)}"
        scope.launch { _ui.update { it.copy(log = (it.log + line).takeLast(30)) }; write("# $line\n") }
    }

    override fun onDestroy() {
        nearby.stopLooking()
        audio.removeOnModeChangedListener(modeListener)
        shared.close()
        scope.cancel()
        music.setDuck(1f)
        spotify.lower(false)
        music.setOutput(null)
        super.onDestroy()
    }

    companion object {
        private const val MAX_LATCHED_SEC = 120
        private const val QUIET_LATCHED_SEC = 6
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
        private const val CHANNEL = "session"
        private const val REQUESTS = "requests"
        private const val MUTE = "app.liftbeats.MUTE"
        private const val LEAVE = "app.liftbeats.LEAVE"
        private const val ANNOUNCE_MS = 45 * 60_000L
        private const val GIVE_UP_MS = 120_000L
        private const val WAKE_MS = 2 * 60 * 60_000L // Renewed every hour.
        private const val KEEP_REPORTS = 20

        fun start(context: Context) { context.startForegroundService(Intent(context, RoomService::class.java)) }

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
