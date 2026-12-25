package app.liftbeats.workout

import org.junit.Assert.*
import org.junit.Test

class BoardTest {
    private val anna = Score("Anna", 3, 12_000, 60, 100, 120); private val ben = Score("Ben", 2, 9_000, 100, 140, 180); private val cem = Score("Cem", 1, 500, 80, 0, 0)

    @Test fun `everyone who shares is seen by all, and stopping removes them`() {
        lateinit var host: Board; val guests = HashMap<String, Board>(); var now = 0L
        host = Board(true) { data, to -> guests[to]!!.onMessage(null, data, now) }
        for (id in listOf("b", "c", "d")) guests[id] = Board(false) { data, _ -> host.onMessage(id, data, now) }
        fun round() { now += Board.EVERY_MS; guests.values.forEach { it.hello(); it.tick(now) }; host.tick(now) }
        host.mine = anna; guests["b"]!!.mine = ben; guests["c"]!!.mine = cem; round()
        assertEquals(setOf(ben, cem), host.others(now).toSet()); assertEquals(setOf(anna, cem), guests["b"]!!.others(now).toSet())
        assertEquals("someone who only watches", setOf(anna, ben, cem), guests["d"]!!.others(now).toSet())
        guests["b"]!!.mine = null; repeat(4) { round() }
        assertEquals(listOf(cem), host.others(now)); assertEquals(listOf(anna), guests["c"]!!.others(now))
        host.mine = null; round(); assertEquals(emptyList<Score>(), guests["c"]!!.others(now))
    }
    @Test fun `other messages and damaged ones do no harm`() {
        val b = Board(true) { _, _ -> }; assertFalse(b.onMessage("x", byteArrayOf(1, 2, 3), 0)); assertFalse(b.onMessage("x", ByteArray(0), 0))
        assertTrue(b.onMessage("x", byteArrayOf(Board.MARK, 1, 5, 0), 0)); assertTrue(b.others(0).isEmpty())
    }
}
