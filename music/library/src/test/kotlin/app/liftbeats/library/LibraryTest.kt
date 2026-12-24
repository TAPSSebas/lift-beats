package app.liftbeats.library

import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private fun song(title: String, artist: String, album: String, track: Int = 0, added: Long = 0) =
        Song("id-$title", title, artist, album, "F", 1000, track, added)
    private val library = Library(listOf(song("b", "X", "Mix", 2, 5), song("A", "Y", "Mix", 1, 9), song("c", "X", "solo", 1, 7)))

    @Test fun `songs can be sorted`() {
        assertEquals(listOf("A", "b", "c"), library.songs().map { it.title })
        assertEquals(listOf("b", "c", "A"), library.songs(Sort.ARTIST).map { it.title })
        assertEquals(listOf("A", "c", "b"), library.songs(Sort.NEWEST).map { it.title })
    }
    @Test fun `albums play in track order`() = assertEquals(listOf("A", "b"), library.find(Group.ALBUMS, "Mix")!!.songs.map { it.title })
    @Test fun `groups describe their contents`() {
        assertEquals("Various artists", library.find(Group.ALBUMS, "Mix")!!.detail)
        assertEquals("X", library.find(Group.ALBUMS, "solo")!!.detail)
        assertEquals("2 songs", library.find(Group.ARTISTS, "X")!!.detail)
        assertNull(library.find(Group.FOLDERS, "gone"))
    }
    @Test fun `search needs every word, in any order and any case`() {
        assertEquals(listOf("c"), library.search("SOLO x").map { it.title })
        assertEquals(3, library.search("  ").size); assertEquals(0, library.search("x zebra").size)
    }
    @Test fun `times read like a clock`() {
        assertEquals("0:00", clock(-5)); assertEquals("3:07", clock(187_900)); assertEquals("1:01:05", clock(3_665_000))
    }
    @Test fun `the same song in two places is listed once`() {
        val copy = song("B", "x", "Mix").copy(id = "other")
        assertEquals(1, MusicLibrary.merge(listOf(song("b", "X", "Mix")), listOf(copy)).size)
        assertEquals(2, MusicLibrary.merge(listOf(song("b", "X", "Mix")), listOf(copy.copy(durationMs = 9000))).size)
    }
    @Test fun `only supported formats are music`() {
        for (f in listOf("a.mp3", "a.WAV", "a.flac", "a.aac", "a.m4a", "a.b.ogg")) assertTrue(f, MusicLibrary.isMusic(f))
        for (f in listOf("a.jpg", "mp3", "a.", "a.mp3.txt")) assertFalse(f, MusicLibrary.isMusic(f))
    }
    @Test fun `songs survive saving`() = song("é \"q\"", "X", "Y", 3, 4).let { assertEquals(it, Song.fromJson(it.toJson())) }
}
