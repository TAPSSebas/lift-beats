package app.liftbeats.jam

/** A song that can be shared. [key] comes from the contents of the file, so it is the same on every phone. */
data class JamSong(val key: String, val title: String, val artist: String, val album: String, val durationMs: Long, val size: Long)

/** One place in the shared queue. */
data class JamItem(val id: Int, val song: JamSong, val addedBy: String)

/** What everyone in the room sees. [atMs] is on this phone's own [jamNow] clock. */
data class JamView(
    val items: List<JamItem> = emptyList(),
    val currentId: Int? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val atMs: Long = 0,
    /** True while the song is still travelling to someone. The music starts when it is there. */
    val waiting: Boolean = false,
    /** How far the current song has arrived on this phone, from 0 to 100. */
    val percent: Int = 100,
    /** Songs whose files are complete on this phone. */
    val ready: Set<String> = emptySet(),
) {
    val current get() = items.firstOrNull { it.id == currentId }
    val index get() = items.indexOfFirst { it.id == currentId }

    /** Where the music should be at [now]. Slightly below the start while a start is being prepared. */
    fun positionAt(now: Long) = if (playing && !waiting) positionMs + (now - atMs) else positionMs
}

enum class JamProblem { QUEUE_FULL, SONG_TOO_LARGE, NO_SPACE, OWNER_LEFT, DAMAGED }

interface JamListener {
    fun onView(view: JamView)
    fun onProblem(problem: JamProblem, title: String?)
}

/** A clock that never jumps when the time of day is changed. */
fun jamNow() = System.nanoTime() / 1_000_000
