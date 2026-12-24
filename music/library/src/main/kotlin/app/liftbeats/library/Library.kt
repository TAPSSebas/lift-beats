package app.liftbeats.library

import org.json.JSONObject

/** A playable file. [id] is its content address and stays the same between scans. */
data class Song(
    val id: String, val title: String, val artist: String, val album: String, val folder: String,
    val durationMs: Long, val track: Int = 0, val addedSec: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("artist", artist).put("album", album)
        .put("folder", folder).put("ms", durationMs).put("track", track).put("added", addedSec)

    companion object {
        fun fromJson(o: JSONObject) = Song(
            o.getString("id"), o.getString("title"), o.optString("artist", UNKNOWN_ARTIST), o.optString("album", UNKNOWN_ALBUM),
            o.optString("folder"), o.optLong("ms"), o.optInt("track"), o.optLong("added"),
        )
        const val UNKNOWN_ARTIST = "Unknown artist"
        const val UNKNOWN_ALBUM = "Unknown album"
    }
}

enum class Group(val label: String) { ALBUMS("Albums"), ARTISTS("Artists"), FOLDERS("Folders") }

enum class Sort(val label: String) { TITLE("Title"), ARTIST("Artist"), NEWEST("Newest first") }

data class SongGroup(val name: String, val detail: String, val songs: List<Song>)

/** Sorted and searchable views over the songs on this phone. */
class Library(songs: List<Song>) {
    private val byId = songs.associateBy { it.id }
    val size get() = byId.size
    private val sorted = Sort.entries.associateWith { sort ->
        songs.sortedWith(
            when (sort) {
                Sort.TITLE -> BY_TITLE
                Sort.ARTIST -> compareBy<Song> { it.artist.lowercase() }.then(BY_ALBUM_ORDER)
                Sort.NEWEST -> compareByDescending<Song> { it.addedSec }.then(BY_TITLE)
            },
        )
    }
    private val groups = Group.entries.associateWith { group ->
        songs.groupBy { it.key(group) }.map { (name, list) ->
            SongGroup(
                name, if (group == Group.ALBUMS) artistOf(list) else songCount(list.size),
                list.sortedWith(if (group == Group.FOLDERS) BY_TITLE else BY_ALBUM_ORDER),
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun songs(sort: Sort = Sort.TITLE): List<Song> = sorted.getValue(sort)
    fun song(id: String) = byId[id]
    fun groups(by: Group): List<SongGroup> = groups.getValue(by)
    fun find(by: Group, name: String) = groups(by).firstOrNull { it.name == name }

    /** Songs that contain every word of [text] in their title, artist or album. */
    fun search(text: String, sort: Sort = Sort.TITLE): List<Song> {
        val words = text.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return songs(sort)
        return songs(sort).filter { s -> "${s.title} ${s.artist} ${s.album}".lowercase().let { all -> words.all { it in all } } }
    }

    private fun Song.key(group: Group) = when (group) {
        Group.ALBUMS -> album
        Group.ARTISTS -> artist
        Group.FOLDERS -> folder
    }

    private fun artistOf(list: List<Song>) = list.map { it.artist }.distinct().singleOrNull() ?: "Various artists"

    companion object {
        private val BY_TITLE = compareBy<Song> { it.title.lowercase() }
        private val BY_ALBUM_ORDER = compareBy<Song>({ it.album.lowercase() }, { it.track }, { it.title.lowercase() })
        val EMPTY = Library(emptyList()) // Last, because it needs the orders above.
    }
}

fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
