package app.liftbeats.library

import org.junit.Assert.*
import org.junit.Test

class PlaylistsTest {
    private val start = Playlists().create("Gym", listOf("a", "b", "c", "a"))
    private fun Playlists.songs() = all.first().songIds

    @Test fun `songs are added once and can be removed and moved`() {
        assertEquals(listOf("a", "b", "c"), start.songs())
        assertEquals(listOf("a", "b", "c", "d"), start.add(1, listOf("b", "d")).songs())
        assertEquals(listOf("a", "c"), start.remove(1, "b").songs())
        assertEquals(listOf("b", "a", "c"), start.move(1, "b", -1).songs())
        assertEquals(start, start.move(1, "a", -1)); assertEquals(start, start.move(1, "gone", 1))
    }
    @Test fun `playlists can be renamed and deleted without mixing them up`() {
        val two = start.create("  ")
        assertEquals("Playlist", two.all[1].name)
        assertEquals(listOf("Gym", "Run"), two.rename(2, " Run ").all.map { it.name })
        assertEquals(listOf(2L), two.delete(1).all.map { it.id })
    }
    @Test fun `playlists survive saving, damage is noticed`() {
        assertEquals(start, Playlists.fromJson(start.toJson()))
        assertNull(Playlists.fromJson(start.toJson().dropLast(5))); assertNull(Playlists.fromJson(""))
    }
}
