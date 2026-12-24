package app.liftbeats.music

data class Song(val title: String, val artist: String, val album: String, val folder: String, val durationMs: Long)

enum class Group(val label: String) { ALBUMS("Albums"), ARTISTS("Artists"), FOLDERS("Folders") }

data class SongGroup(val name: String, val detail: String, val songs: List<Song>)

/** Sorted views over a list of songs. [isSample] marks placeholder songs that cannot be played. */
class Library(songs: List<Song>, val isSample: Boolean) {
    val songs = songs.sortedBy { it.title.lowercase() }

    private val groups = Group.entries.associateWith { group ->
        songs.groupBy { it.key(group) }.map { (name, list) ->
            SongGroup(name, if (group == Group.ALBUMS) artistOf(list) else songCount(list.size), list)
        }.sortedBy { it.name.lowercase() }
    }

    fun groups(by: Group): List<SongGroup> = groups.getValue(by)
    fun find(by: Group, name: String) = groups(by).firstOrNull { it.name == name }

    private fun Song.key(group: Group) = when (group) {
        Group.ALBUMS -> album
        Group.ARTISTS -> artist
        Group.FOLDERS -> folder
    }

    private fun artistOf(list: List<Song>) = list.map { it.artist }.distinct().singleOrNull() ?: "Various artists"

    companion object {
        /** Invented songs that show the layout until step 3 reads the phone's own music. */
        val SAMPLE = Library(
            listOf(
                Song("Warm Up Slowly", "Paper Engines", "First Set", "Gym", 201_000),
                Song("Chalk Dust", "Paper Engines", "First Set", "Gym", 187_000),
                Song("One More Rep", "Paper Engines", "First Set", "Gym", 224_000),
                Song("Night Tram", "Loma Vey", "Low Lights", "Evening", 252_000),
                Song("Glass Harbour", "Loma Vey", "Low Lights", "Evening", 236_000),
                Song("Second Wind", "Odd Meridian", "Long Way Up", "Running", 178_000),
                Song("Switchbacks", "Odd Meridian", "Long Way Up", "Running", 213_000),
                Song("The View From Here, After All of Those Stairs", "Odd Meridian", "Long Way Up", "Running", 305_000),
            ),
            isSample = true,
        )
    }
}

fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
