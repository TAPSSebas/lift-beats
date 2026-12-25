package app.liftbeats.spike

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.liftbeats.jam.Jam
import app.liftbeats.jam.JamFiles
import app.liftbeats.jam.JamGuest
import app.liftbeats.jam.JamHost
import app.liftbeats.jam.JamItem
import app.liftbeats.jam.JamListener
import app.liftbeats.jam.JamProblem
import app.liftbeats.jam.JamSong
import app.liftbeats.jam.JamView
import app.liftbeats.jam.jamNow
import app.liftbeats.library.Song
import app.liftbeats.player.MusicPlayer
import app.liftbeats.player.Remote
import app.liftbeats.player.RoomMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap

data class SharedState(
    val view: JamView = JamView(), val listening: Boolean = true,
    /** Songs being prepared on this phone before the others can see them. */
    val adding: Int = 0,
    val notice: String? = null,
)

/** Joins the room's shared queue to this phone's songs and player. Use from the main thread. */
class SharedQueue(private val context: Context, private val scope: CoroutineScope, private val music: MusicPlayer) : JamListener, Remote {
    private var jam: Jam? = null
    private var files: JamFiles? = null
    private val own: MutableMap<String, Song> = ConcurrentHashMap()
    private val _state = MutableStateFlow(SharedState())
    val state = _state.asStateFlow()
    private val view get() = _state.value.view

    private val dir get() = File(context.cacheDir, "room-songs")

    init { scope.launch(Dispatchers.IO) { if (jam == null) dir.deleteRecursively() } } // Left behind if Android stopped the app.

    fun openAsHost(name: () -> String, guests: () -> Map<String, String>, send: (String?, ByteArray, Boolean) -> Unit) = open { JamHost(it, name, this, guests, send = send) }
    fun openAsGuest(send: (String?, ByteArray, Boolean) -> Unit) = open { JamGuest(it, this, send) }

    private fun open(make: (JamFiles) -> Jam) {
        close()
        // A folder of its own for each room, because the last one may still be closing.
        val f = JamFiles(File(dir, "${jamNow()}")).also { files = it }
        jam = make(f).also { it.listening = _state.value.listening; it.start() }
    }

    fun close() {
        jam?.close()
        jam = null
        files = null
        own.clear()
        _state.update { SharedState(listening = it.listening, notice = it.notice) }
        music.leaveRoom()
    }

    fun onMessage(from: String?, data: ByteArray) { jam?.onMessage(from, data) }

    fun setListening(on: Boolean) { jam?.listening = on; _state.update { it.copy(listening = on) }; follow() }
    fun adder(item: JamItem) = if (item.song.key in own) "you" else item.addedBy
    fun clearNotice() = _state.update { it.copy(notice = null) }
    fun clear() { jam?.clear() }

    /** Offers songs to everyone. Each is read once first, so that a damaged copy is noticed. */
    fun add(songs: List<Song>) {
        val j = jam ?: return
        val f = files ?: return
        val some = songs.take(MAX_AT_ONCE)
        _state.update { it.copy(adding = it.adding + some.size, notice = if (some.size == 1) "Added ${some[0].title} for everyone" else "Adding ${some.size} songs for everyone") }
        scope.launch {
            for (song in some) {
                val offered = withContext(Dispatchers.IO) { try { f.offer { openSong(song.id) } } catch (_: IOException) { null } catch (_: SecurityException) { null } }
                _state.update { it.copy(adding = (it.adding - 1).coerceAtLeast(0)) }
                if (jam !== j) return@launch
                if (offered == null || offered.second == 0L) { _state.update { it.copy(notice = "${song.title} could not be opened, so it was not shared.") }; continue }
                own[offered.first] = song
                j.add(JamSong(offered.first, song.title, song.artist, song.album, song.durationMs, offered.second))
            }
        }
    }

    private fun openSong(id: String): FileChannel {
        val file = context.contentResolver.openFileDescriptor(Uri.parse(id), "r") ?: throw IOException("No file")
        return ParcelFileDescriptor.AutoCloseInputStream(file).channel
    }

    // --- From the room ---

    override fun onView(view: JamView) {
        scope.launch {
            if (jam == null) return@launch
            val before = _state.value.view
            _state.update { it.copy(view = view) }
            if (before.items.isEmpty() && view.items.isNotEmpty() && view.items[0].song.key !in own) {
                _state.update { it.copy(notice = "${view.items[0].addedBy} started a shared queue") }
            }
            follow()
        }
    }

    override fun onProblem(problem: JamProblem, title: String?) {
        val name = title ?: "A song"
        val text = when (problem) {
            JamProblem.QUEUE_FULL -> "The shared queue is full. Remove some songs first."
            JamProblem.SONG_TOO_LARGE -> "$name is too large to share."
            JamProblem.NO_SPACE -> "This phone has too little free storage to receive $name."
            JamProblem.OWNER_LEFT -> "$name was removed, because the person who added it left."
            JamProblem.DAMAGED -> "$name did not arrive correctly."
        }
        scope.launch { _state.update { it.copy(notice = text) } }
    }

    private fun follow() {
        val s = _state.value
        val v = s.view
        val at = v.index
        if (jam == null || !s.listening || at < 0) return music.leaveRoom()
        fun file(i: Int): Uri? = v.items.getOrNull(i)?.song?.key?.let { key -> own[key]?.let { Uri.parse(it.id) } ?: if (key in v.ready) files?.file(key)?.let(Uri::fromFile) else null }
        val here = file(at)
        music.followRoom(
            RoomMusic(
                queue = v.items.mapIndexed { i, it -> own[it.song.key] ?: it.song.toSong(if (i in at - 2..at + 3) file(i) else null) },
                addedBy = v.items.map(::adder), index = at, playing = v.playing, startMs = v.positionMs,
                note = when {
                    here == null -> "Getting the song, ${v.percent}%"
                    v.waiting && v.playing -> "Waiting until everyone has the song"
                    else -> null
                },
                itemId = v.currentId!!, file = here, nextId = v.items.getOrNull(at + 1)?.id ?: 0, nextFile = file(at + 1),
                place = { if (v.waiting) v.positionMs - 1 else v.positionAt(jamNow()) },
            ),
            this,
        )
    }

    private fun JamSong.toSong(file: Uri?) = Song(file?.toString() ?: "room:$key", title, artist, album, "", durationMs)

    // --- Buttons ---

    override fun play() { jam?.play() }
    override fun pause() { jam?.pause() }
    override fun next() { view.currentId?.let { jam?.next(it) } }
    override fun previous() {
        val id = view.currentId ?: return
        val before = view.items.getOrNull(view.index - 1)
        if (before == null || view.positionAt(jamNow()) > 3_000) jam?.seek(id, 0) else jam?.jump(before.id)
    }
    override fun seekTo(ms: Long) { view.currentId?.let { jam?.seek(it, ms) } }
    override fun playAt(index: Int) { view.items.getOrNull(index)?.let { jam?.jump(it.id) } }
    override fun remove(index: Int) { view.items.getOrNull(index)?.let { jam?.remove(it.id) } }
    override fun move(index: Int, by: Int) { view.items.getOrNull(index)?.let { jam?.move(it.id, by) } }

    private companion object { const val MAX_AT_ONCE = 25 }
}
