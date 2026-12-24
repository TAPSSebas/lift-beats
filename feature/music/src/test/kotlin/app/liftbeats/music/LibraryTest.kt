package app.liftbeats.music

import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private fun song(title: String, artist: String, album: String) = Song(title, artist, album, "F", 1000)
    private val library = Library(listOf(song("b", "X", "Mix"), song("A", "Y", "Mix"), song("c", "X", "solo")), isSample = false)

    @Test fun `songs and groups are sorted without regard to case`() {
        assertEquals(listOf("A", "b", "c"), library.songs.map { it.title })
        assertEquals(listOf("Mix", "solo"), library.groups(Group.ALBUMS).map { it.name })
    }

    @Test fun `groups describe their contents`() {
        assertEquals("Various artists", library.find(Group.ALBUMS, "Mix")!!.detail)
        assertEquals("X", library.find(Group.ALBUMS, "solo")!!.detail)
        assertEquals("2 songs", library.find(Group.ARTISTS, "X")!!.detail)
        assertEquals("1 song", library.find(Group.ARTISTS, "Y")!!.detail)
        assertNull(library.find(Group.FOLDERS, "gone"))
    }

    @Test fun `times read like a clock`() {
        assertEquals("0:00", clock(-5)); assertEquals("3:07", clock(187_900)); assertEquals("1:01:05", clock(3_665_000))
    }
}
