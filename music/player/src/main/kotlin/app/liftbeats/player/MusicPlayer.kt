package app.liftbeats.player

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.util.AtomicFile
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.liftbeats.library.Song
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

enum class Repeat { OFF, ALL, ONE }

data class PlayerState(
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.OFF,
    val boostDb: Int = 0,
    /** Something the user should be told once. */
    val problem: String? = null,
    /** Set while this phone plays along with the room. [queue] is then the shared one. */
    val shared: Shared? = null,
) {
    val song get() = queue.getOrNull(index)
}

/** [addedBy] has a name for every song in the queue. [note] explains why nothing is heard. */
data class Shared(val addedBy: List<String>, val note: String? = null)

/** Carries the player's buttons to everyone in the room. */
interface Remote {
    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun playAt(index: Int)
    fun remove(index: Int)
    fun move(index: Int, by: Int)
}

/** What the room plays now. A song without a file yet has a null [file]. */
class RoomMusic(
    val queue: List<Song>, val addedBy: List<String>, val index: Int, val playing: Boolean, val startMs: Long, val note: String?,
    /** Tells two places of the same song apart. */
    val itemId: Int, val file: Uri?, val nextId: Int, val nextFile: Uri?, val place: () -> Long,
)

/**
 * The one music player in the app. [PlaybackService] shows it on the lock screen and keeps it alive
 * in the background; voice chat borrows its volume and output. Use from the main thread.
 */
@OptIn(UnstableApi::class) // Media3 may still change a few of these calls; they are used only here.
class MusicPlayer private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val queueFile = AtomicFile(File(context.filesDir, "queue.json"))
    private val audioSession = context.getSystemService(AudioManager::class.java).generateAudioSessionId()
    private var normal: List<String>? = null
    private var songs = emptyList<Song>()
    private var failures = 0
    private var ticker: Job? = null
    private var saving: Job? = null
    private var connection: ListenableFuture<MediaController>? = null
    private var booster: LoudnessEnhancer? = null
    private var boosting: Job? = null

    internal val player: ExoPlayer = ExoPlayer.Builder(
        // Raw AAC and some MP3 files have no index. Seeking in those works from the average bit rate.
        context, DefaultMediaSourceFactory(context, DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)),
    )
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    private val follower: Follower = Follower(player, scope) { publish() }
    private var remote: Remote? = null
    private var room: RoomMusic? = null
    /** For the lock screen and headphone buttons, which must also work for the whole room. */
    internal val controls: Player = Controls()

    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    init {
        player.audioSessionId = audioSession
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = publish()
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                count()
                if (isPlaying) failures = 0
                ticker?.cancel()
                if (isPlaying) ticker = scope.launch { while (true) { delay(10_000); savePosition(); count() } } else savePosition()
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { savePosition(); count(); again = true }
            override fun onPlayerError(error: PlaybackException) = onFailure(error)
        })
        restore()
        setBoost(prefs.getInt("boost", 0))
    }

    private var counted: Song? = null
    private var countedAt = 0L
    private var again = false

    /** Reports listening time in pieces, so little is lost if Android stops the app. */
    private fun count() {
        val now = System.nanoTime() / 1_000_000
        counted?.let { if (now > countedAt) onListened?.invoke(it, now - countedAt, remote != null, again) }
        if (counted != null) again = false
        counted = if (player.isPlaying) (room?.let { it.queue.getOrNull(it.index) } ?: songs.getOrNull(player.currentMediaItemIndex)) else null
        countedAt = now
    }

    // --- Playing ---

    fun play(list: List<Song>, index: Int, shuffle: Boolean = _state.value.shuffle) {
        if (list.isEmpty() || remote != null) return
        var order = QueueOrder(list, index.coerceIn(list.indices))
        if (shuffle) order = order.shuffle()
        songs = order.songs
        normal = order.normal
        failures = 0
        player.setMediaItems(songs.map(::item), order.index, 0)
        start()
        saveQueue()
    }

    fun playPause() { if (_state.value.playing) pause() else resume() }
    fun pause() { remote?.pause() ?: player.pause() }
    private fun resume() {
        val r = remote
        when {
            r == null -> if (player.mediaItemCount > 0) start()
            follower.heldBack -> { follower.heldBack = false; if (room?.playing != true) r.play() }
            else -> r.play()
        }
    }

    /** The lock-screen session must exist before the sound starts, or Android may stop the app in the background. */
    private fun connect() {
        if (connection == null) connection = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
    }

    private fun start() {
        connect()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
        player.play()
    }

    fun next() { remote?.next() ?: if (player.hasNextMediaItem()) player.seekToNextMediaItem() else Unit }

    /** Goes back to the start of the song first, like most players. */
    fun previous() { remote?.previous() ?: player.seekToPrevious() }
    fun seekTo(ms: Long) { remote?.seekTo(ms) ?: run { player.seekTo(ms); savePosition() } }
    val positionMs get() = room?.let { if (it.file == null || follower.heldBack) it.place().coerceIn(0, durationMs) else player.currentPosition } ?: player.currentPosition
    val durationMs get() = if (player.duration > 0) player.duration else _state.value.song?.durationMs ?: 0

    fun setRepeat(r: Repeat) {
        if (remote != null) return
        player.repeatMode = when (r) { Repeat.OFF -> Player.REPEAT_MODE_OFF; Repeat.ALL -> Player.REPEAT_MODE_ALL; Repeat.ONE -> Player.REPEAT_MODE_ONE }
        prefs.edit { putString("repeat", r.name) }
    }

    fun setShuffle(on: Boolean) {
        if (remote != null) return
        val now = QueueOrder(songs, player.currentMediaItemIndex, normal)
        val order = if (on) now.shuffle() else now.unshuffle()
        // The current song stays in the player, so nothing is interrupted.
        val at = player.currentMediaItemIndex
        if (songs.isNotEmpty()) {
            player.removeMediaItems(at + 1, player.mediaItemCount)
            player.removeMediaItems(0, at)
            player.addMediaItems(order.songs.drop(order.index + 1).map(::item))
            player.addMediaItems(0, order.songs.take(order.index).map(::item))
        }
        songs = order.songs
        normal = if (on) order.normal ?: emptyList() else null
        publish()
        saveQueue()
    }

    // --- Queue ---

    fun playAt(index: Int) { remote?.playAt(index) ?: if (index in songs.indices) { player.seekToDefaultPosition(index); start() } else Unit }
    fun playNext(song: Song) = insert(song, if (songs.isEmpty()) 0 else player.currentMediaItemIndex + 1)
    fun enqueue(song: Song) = insert(song, songs.size)

    private fun insert(song: Song, at: Int) {
        if (remote != null) return
        songs = songs.toMutableList().apply { add(at, song) }
        player.addMediaItem(at, item(song))
        if (songs.size == 1) player.prepare()
        publish()
        saveQueue()
    }

    fun remove(index: Int) {
        remote?.let { return it.remove(index) }
        if (index !in songs.indices) return
        songs = songs.toMutableList().apply { removeAt(index) }
        player.removeMediaItem(index)
        publish()
        saveQueue()
    }

    fun move(index: Int, by: Int) {
        remote?.let { return it.move(index, by) }
        val to = index + by
        if (index !in songs.indices || to !in songs.indices) return
        songs = songs.toMutableList().apply { add(to, removeAt(index)) }
        player.moveMediaItem(index, to)
        publish()
        saveQueue()
    }

    // --- Playing along with a room ---

    /** Plays what the room plays. The own queue waits, and comes back paused after [leaveRoom]. */
    fun followRoom(music: RoomMusic, buttons: Remote) {
        if (remote == null) {
            player.pause()
            saveQueue()
            remote = buttons
            follower.start()
        }
        room = music
        if (music.playing) connect()
        val song = music.queue.getOrNull(music.index)
        follower.follow(
            Follower.Target(
                music.file?.let { f -> song?.let { roomItem(it, music.itemId, f) } }, music.nextFile?.let { f -> music.queue.getOrNull(music.index + 1)?.let { roomItem(it, music.nextId, f) } },
                music.playing, music.startMs, music.place,
            ),
        )
        publish()
    }

    fun leaveRoom() {
        if (remote == null) return
        follower.stop()
        player.clearMediaItems()
        remote = null // Only now, or the room's place would be saved as that of the own queue.
        room = null
        songs = emptyList()
        normal = null
        saving?.let { job -> scope.launch { job.join(); if (remote == null && songs.isEmpty()) restore() } } ?: restore()
        publish()
    }

    private fun roomItem(s: Song, id: Int, file: Uri) = item(s).buildUpon().setMediaId("room:$id").setUri(file).build()

    /** The media session talks to this instead of the player. */
    private inner class Controls : ForwardingPlayer(player) {
        override fun play() { if (remote != null) resume() else super.play() }
        override fun pause() { if (remote != null) this@MusicPlayer.pause() else super.pause() }
        override fun setPlayWhenReady(on: Boolean) { if (on) play() else pause() }
        override fun seekToNext() { if (remote != null) next() else super.seekToNext() }
        override fun seekToNextMediaItem() { if (remote != null) next() else super.seekToNextMediaItem() }
        override fun seekToPrevious() { if (remote != null) previous() else super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { if (remote != null) previous() else super.seekToPreviousMediaItem() }
        override fun seekTo(positionMs: Long) { if (remote != null) this@MusicPlayer.seekTo(positionMs) else super.seekTo(positionMs) }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) { if (remote != null) this@MusicPlayer.seekTo(positionMs) else super.seekTo(mediaItemIndex, positionMs) }
    }

    // --- Sound ---

    /** Used by voice chat to lower the music, from 0 to 1. */
    fun setDuck(volume: Float) { player.volume = volume }

    /** Voice chat sends the music along when it needs the earbuds' microphone; null is Android's choice. */
    fun setOutput(device: AudioDeviceInfo?) = player.setPreferredAudioDevice(device)

    /** Makes music louder than the phone's own maximum. Android's effect limits loud peaks. */
    fun setBoost(db: Int) {
        val value = db.coerceIn(BOOST)
        _state.update { it.copy(boostDb = value) }
        boosting?.cancel()
        if (applyBoost(value)) return
        // Android can refuse for a moment, such as while a song starts. Only repeated refusals count.
        boosting = scope.launch {
            repeat(5) { delay(400); if (applyBoost(value)) return@launch }
            _state.update { it.copy(boostDb = 0, problem = "This phone does not support boosting music.") }
        }
    }

    private fun applyBoost(value: Int): Boolean = try {
        if (value > 0 && booster == null) booster = LoudnessEnhancer(audioSession)
        booster?.setTargetGain(value * 100)
        booster?.enabled = value > 0
        prefs.edit { putInt("boost", value) }
        true
    } catch (_: RuntimeException) { // Phones without this effect throw different kinds.
        runCatching { booster?.release() }
        booster = null
        value == 0
    }

    /** True once Android really applies the boost. */
    val boosted get() = booster?.enabled == true

    fun clearProblem() = _state.update { it.copy(problem = null) }

    // --- Problems ---

    private fun onFailure(error: PlaybackException) {
        val name = _state.value.song?.title ?: "This song"
        if (remote != null) {
            // The others may be able to play it, so only say so here. The next song tries again.
            _state.update { it.copy(problem = "$name cannot be played on this phone. The others still hear it.") }
            return
        }
        val why = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION, PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                "$name could not be opened. It may have been moved or deleted."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "$name uses a sound format this phone cannot play, such as Apple Lossless."
            else -> "$name cannot be played. The file may be damaged."
        }
        _state.update { it.copy(problem = why) }
        // Skip to the next song, but give up when nothing in the queue works.
        if (++failures < minOf(songs.size, MAX_FAILURES) && player.hasNextMediaItem() && player.playWhenReady) {
            player.seekToNextMediaItem()
            player.prepare()
        } else player.pause()
    }

    // --- Memory ---

    private fun item(s: Song) = MediaItem.Builder().setMediaId(s.id).setUri(s.id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setAlbumTitle(s.album)
            .setArtworkUri(Uri.parse(s.id)) // The song itself; [CoverLoader] takes the picture out of it.
            .build(),
    ).build()

    private fun publish() = _state.update {
        val r = room
        if (r != null) it.copy(
            queue = r.queue, index = r.index, playing = r.playing && !follower.heldBack, shuffle = false, repeat = Repeat.OFF,
            shared = Shared(r.addedBy, if (follower.heldBack && r.playing) "Paused on this phone" else r.note),
        ) else it.copy(
            shared = null,
            queue = songs, index = player.currentMediaItemIndex, playing = player.isPlaying, shuffle = normal != null,
            repeat = when (player.repeatMode) { Player.REPEAT_MODE_ONE -> Repeat.ONE; Player.REPEAT_MODE_ALL -> Repeat.ALL; else -> Repeat.OFF },
        )
    }

    private fun savePosition() {
        if (remote != null) return // That is the room's music.
        // A queue that finished starts again from the top, not at the silent end of its last song.
        val ended = player.playbackState == Player.STATE_ENDED
        prefs.edit { putInt("index", if (ended) 0 else player.currentMediaItemIndex); putLong("position", if (ended) 0 else player.currentPosition) }
    }

    private fun saveQueue() {
        savePosition()
        val list = songs
        val order = normal
        saving?.cancel()
        saving = scope.launch(Dispatchers.Default) {
            delay(300) // Several quick changes become one write.
            val o = JSONObject().put("songs", JSONArray(list.map { it.toJson() }))
            if (order != null) o.put("normal", JSONArray(order))
            val bytes = o.toString().toByteArray()
            withContext(Dispatchers.IO) {
                try {
                    val out = queueFile.startWrite()
                    try { out.write(bytes); queueFile.finishWrite(out) } catch (e: IOException) { queueFile.failWrite(out); throw e }
                } catch (_: IOException) {
                    // Only the remembered queue is lost; the music itself is not affected.
                }
            }
        }
    }

    private fun restore() {
        setRepeat(Repeat.entries.firstOrNull { it.name == prefs.getString("repeat", null) } ?: Repeat.OFF)
        try {
            val o = JSONObject(queueFile.readFully().decodeToString())
            val a = o.getJSONArray("songs")
            songs = List(a.length()) { Song.fromJson(a.getJSONObject(it)) }
            normal = o.optJSONArray("normal")?.let { n -> List(n.length()) { n.getString(it) } }
        } catch (_: IOException) {
            return // Nothing was playing before.
        } catch (_: JSONException) {
            return
        }
        if (songs.isEmpty()) return
        player.setMediaItems(songs.map(::item), prefs.getInt("index", 0).coerceIn(songs.indices), prefs.getLong("position", 0))
        publish()
    }

    companion object {
        /** More than this mostly adds distortion. */
        val BOOST = 0..15
        private const val MAX_FAILURES = 10

        /** Song, milliseconds heard, whether it was in a shared queue, and whether it started afresh. */
        var onListened: ((Song, Long, Boolean, Boolean) -> Unit)? = null

        @SuppressLint("StaticFieldLeak") // Holds the application context only.
        private var instance: MusicPlayer? = null
        fun get(context: Context) = instance ?: MusicPlayer(context.applicationContext).also { instance = it }
    }
}
