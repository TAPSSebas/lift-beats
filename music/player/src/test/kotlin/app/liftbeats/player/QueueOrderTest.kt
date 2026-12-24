package app.liftbeats.player

import app.liftbeats.library.Song
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class QueueOrderTest {
    private fun song(id: String) = Song(id, id, "x", "y", "z", 1)
    private val songs = ('a'..'z').map { song("$it") }

    @Test fun `shuffling keeps the current song and every other song`() {
        val q = QueueOrder(songs, 5).shuffle(Random(1))
        assertEquals("f", q.songs[q.index].id); assertEquals(songs.toSet(), q.songs.toSet()); assertEquals(26, q.songs.size)
        assertNotEquals(songs, q.songs); assertTrue(q.shuffled)
    }
    @Test fun `turning shuffle off restores the order around the current song`() {
        val q = QueueOrder(songs, 5).shuffle(Random(1)).copy(index = 7)
        val back = q.unshuffle()
        assertEquals(songs, back.songs); assertEquals(q.songs[7], back.songs[back.index]); assertFalse(back.shuffled)
    }
    @Test fun `songs added while shuffled go last`() {
        val q = QueueOrder(songs, 0).shuffle(Random(1)).let { it.copy(songs = it.songs.toMutableList().apply { add(1, song("new")) }) }
        assertEquals("new", q.unshuffle().songs.last().id)
    }
    @Test fun `an empty queue is harmless`() { assertEquals(QueueOrder(), QueueOrder().shuffle()); assertEquals(QueueOrder(), QueueOrder().unshuffle()) }
}
