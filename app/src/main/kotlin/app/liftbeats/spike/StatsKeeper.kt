package app.liftbeats.spike

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import app.liftbeats.library.Song
import app.liftbeats.player.MusicPlayer
import app.liftbeats.settings.Day
import app.liftbeats.settings.Stats
import app.liftbeats.voice.Talk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.LocalDate

class LiftBeats : Application() {
    override fun onCreate() {
        super.onCreate()
        // Set here, because music can start from a headphone button without the app on screen.
        MusicPlayer.onListened = { song, ms, together, again -> StatsKeeper.get(this).listened(song, ms, together, again) }
    }
}

/** Collects the numbers for the stats page. They never leave this phone. Use from the main thread. */
class StatsKeeper private constructor(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(File(context.filesDir, "stats.json"))
    private val _state = MutableStateFlow(try { Stats.fromJson(file.readFully().decodeToString()) } catch (_: IOException) { Stats() })
    val state = _state.asStateFlow()
    private var saving: Job? = null
    private var song: String? = null
    private var heard = 0L

    val today get() = LocalDate.now().toEpochDay()

    fun roomOpened() = add(Day(today, rooms = 1))
    fun inRoom(ms: Long, talk: Talk, friendsMs: Long) = add(Day(today, talk, friendsMs, roomMs = ms))

    fun listened(s: Song, ms: Long, together: Boolean, again: Boolean) {
        if (s.id != song || again) { song = s.id; heard = 0 }
        val enough = minOf(30_000, s.durationMs / 2)
        // Skipping through songs does not count as playing them.
        val counts = heard < enough && heard + ms >= enough
        heard += ms
        add(Day(today, musicMs = ms, togetherMs = if (together) ms else 0, songs = if (counts) 1 else 0))
        if (counts) _state.update { it.played(s.title, s.artist) }
    }

    fun clear() { _state.value = Stats(); save(0) }

    private fun add(d: Day) { _state.update { it.add(d) }; if (saving?.isActive != true) save(30_000) }

    private fun save(wait: Long) {
        saving?.cancel()
        saving = scope.launch {
            delay(wait) // Many small changes become one write.
            val text = _state.value
            launch(disk) {
                try {
                    val out = file.startWrite()
                    try { out.write(text.toJson().toByteArray()); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); throw e }
                } catch (_: IOException) {
                    // Only numbers for fun; the next save tries again.
                }
            }
        }
    }
    /** Call when the app may be stopped soon. */
    fun saveNow() { if (saving?.isActive == true) save(0) }

    companion object {
        private var instance: StatsKeeper? = null
        fun get(context: Context) = instance ?: StatsKeeper(context.applicationContext).also { instance = it }
    }
}
