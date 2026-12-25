package app.liftbeats.voice
import org.junit.Assert.*
import org.junit.Test

class TalkTallyTest {
    private val hang = VoiceGate.HANG_FRAMES
    private fun TalkTally.say(frames: Int, db: Int?) { repeat(frames) { onFrame(true, true, db, false) }; repeat(hang) { onFrame(true, false, 40, false) }; onFrame(false, false, null, false) }
    @Test fun `counts turns without the silence after them`() {
        val t = TalkTally(); t.say(100, 70); t.say(50, 60); val r = t.take()
        assertEquals(2, r.turns); assertEquals(150L * FRAME_MS, r.ms); assertEquals(66, r.averageDb); assertEquals(70, r.loudest)
    }
    @Test fun `taking it in pieces gives the same total`() {
        val t = TalkTally(); var sum = Talk(); repeat(5) { t.say(77, 65); }; val whole = t.take()
        val u = TalkTally(); repeat(5) { repeat(77) { i -> u.onFrame(true, true, 65, false); if (i % 10 == 0) sum += u.take() }; repeat(hang) { u.onFrame(true, false, 40, false); sum += u.take() }; u.onFrame(false, false, null, false); sum += u.take() }
        assertEquals(whole, sum); assertEquals(385L * FRAME_MS, sum.ms)
    }
    @Test fun `no level without a meter, and silence counts for nothing`() {
        val t = TalkTally(); t.say(10, null); assertNull(t.take().averageDb); repeat(500) { t.onFrame(false, false, null, false) }; assertEquals(Talk(), t.take())
    }
}
