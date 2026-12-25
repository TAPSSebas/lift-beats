package app.liftbeats.settings
import app.liftbeats.voice.Talk
import org.junit.Assert.*
import org.junit.Test

class StatsTest {
    private fun day(d: Long, ms: Long = 1_000) = Day(d, Talk(ms, 2, 700, 10, 75, 1), 500, 1, 60_000, 9_000, 3_000, 4)
    @Test fun `a day adds up and survives saving`() {
        val s = Stats().add(day(100)).add(day(100)).add(day(101)).played("A", "B").played("A", "B").played("C", "D")
        assertEquals(2_000, s.days[0].talk.ms); assertEquals(2, s.days.size); assertEquals(s, Stats.fromJson(s.toJson())); assertEquals(Triple("A", "B", 2), s.favourites(1).single())
        assertEquals(1_000, s.total(101, 1).talk.ms); assertEquals(3_000, s.total(101, 7).talk.ms); assertEquals(70, s.total(101, null).talk.averageDb)
    }
    @Test fun `old days are folded but not lost`() {
        var s = Stats(); for (d in 1L..200) s = s.add(day(d)); assertEquals(Stats.KEEP_DAYS, s.days.size); assertEquals(200_000, s.total(200, null).talk.ms); assertEquals(7_000, s.total(200, 7).talk.ms)
    }
    @Test fun `the song list stays small and keeps favourites`() {
        var s = Stats(); repeat(5) { s = s.played("Fav", "X") }; repeat(1_000) { s = s.played("S$it", "Y") }
        assertTrue(s.plays.size <= Stats.KEEP_SONGS); assertEquals("Fav", s.favourites(1)[0].first); assertTrue("S999\nY" in s.plays)
    }
    @Test fun `damaged files give empty stats`() { for (t in listOf("", "{", "{\"days\":[[1]]}", "[]")) assertEquals(Stats(), Stats.fromJson(t)) }
    @Test fun `times read naturally`() { assertEquals("0 s", spell(0)); assertEquals("4.2 s", spell(4_210)); assertEquals("45 s", spell(45_400)); assertEquals("3 min", spell(190_000)); assertEquals("2 h 5 min", spell(7_500_000)) }
}
