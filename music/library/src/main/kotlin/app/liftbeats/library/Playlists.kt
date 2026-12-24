package app.liftbeats.library

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Playlist(val id: Long, val name: String, val songIds: List<String>)

/** The user's playlists. Every change returns a new copy, so what is on screen never shifts underneath. */
data class Playlists(val all: List<Playlist> = emptyList()) {
    fun find(id: Long) = all.firstOrNull { it.id == id }

    fun create(name: String, songs: List<String> = emptyList()): Playlists =
        Playlists(all + Playlist((all.maxOfOrNull { it.id } ?: 0) + 1, clean(name), songs.distinct()))

    fun rename(id: Long, name: String) = change(id) { it.copy(name = clean(name)) }
    fun delete(id: Long) = Playlists(all.filter { it.id != id })

    /** Songs that are already in the playlist are not added twice. */
    fun add(id: Long, songs: List<String>) = change(id) { it.copy(songIds = (it.songIds + songs).distinct()) }
    fun remove(id: Long, song: String) = change(id) { it.copy(songIds = it.songIds - song) }
    fun move(id: Long, song: String, by: Int) = change(id) { it.copy(songIds = it.songIds.moved(it.songIds.indexOf(song), by)) }

    private fun change(id: Long, block: (Playlist) -> Playlist) = Playlists(all.map { if (it.id == id) block(it) else it })

    fun toJson(): String = JSONArray(
        all.map { JSONObject().put("id", it.id).put("name", it.name).put("songs", JSONArray(it.songIds)) },
    ).toString()

    companion object {
        private fun clean(name: String) = name.trim().take(60).ifEmpty { "Playlist" }

        /** Returns null if the text is damaged, so that the caller can keep the file for rescue. */
        fun fromJson(text: String): Playlists? = try {
            val a = JSONArray(text)
            Playlists(
                List(a.length()) { i ->
                    val o = a.getJSONObject(i)
                    val s = o.getJSONArray("songs")
                    Playlist(o.getLong("id"), o.getString("name"), List(s.length()) { s.getString(it) })
                },
            )
        } catch (_: JSONException) {
            null
        }
    }
}

/** Moves one item, stopping at either end. */
fun <T> List<T>.moved(from: Int, by: Int): List<T> {
    if (from !in indices) return this
    val to = (from + by).coerceIn(indices)
    return toMutableList().apply { add(to, removeAt(from)) }
}
