package app.liftbeats.voice

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class LoudnessMeterTest {
    /** A tone the meter should read as [db]. */
    private fun sound(db: Int) = ShortArray(FRAME_SAMPLES) {
        (2500 * 10.0.pow((db - 90) / 20.0) * sqrt(2.0) * sin(2 * PI * 500 * it / SAMPLE_RATE)).toInt().toShort()
    }
    private fun LoudnessMeter.beeps(db: Int, frames: Int) = sound(db).let { s -> (0 until frames).count { onFrame(s) } }

    @Test fun `reads the expected level across the range`() {
        for (db in listOf(55, 70, 90, 100)) {
            val m = LoudnessMeter(); m.beeps(db, 100); assertEquals(db.toFloat(), m.levelDb!!.toFloat(), 1f)
        }
    }
    @Test fun `limit is adjustable`() {
        assertEquals(1, LoudnessMeter(LoudnessSettings(limitDb = 70)).beeps(75, 50))
        assertEquals(0, LoudnessMeter(LoudnessSettings(limitDb = 90)).beeps(75, 500))
        assertEquals(1, LoudnessMeter(LoudnessSettings(limitDb = 90)).beeps(95, 50))
    }
    @Test fun `switched off means no beep and no reading`() {
        val m = LoudnessMeter(LoudnessSettings(enabled = false, limitDb = 50))
        assertEquals(0, m.beeps(100, 500)); assertNull(m.levelDb)
    }
    @Test fun `limit and switch apply immediately`() {
        val m = LoudnessMeter(LoudnessSettings(limitDb = 90)); assertEquals(0, m.beeps(80, 100))
        m.settings = LoudnessSettings(limitDb = 70); assertEquals(1, m.beeps(80, 30))
        m.settings = LoudnessSettings(enabled = false); m.beeps(80, 1); assertNull(m.levelDb)
    }
    @Test fun `a brief bump does not beep`() {
        val m = LoudnessMeter(LoudnessSettings(limitDb = 80)); m.beeps(50, 50)
        assertEquals(0, m.beeps(88, 3) + m.beeps(50, 50))
    }
    @Test fun `repeats while still too loud but not constantly`() {
        val n = LoudnessMeter(LoudnessSettings(limitDb = 70)).beeps(85, 500) // Ten seconds.
        assertTrue("beeps $n", n in 4..7)
    }
    @Test fun `calibration shifts the reading`() {
        val m = LoudnessMeter(LoudnessSettings(limitDb = 100, calibrationDb = -10)); m.beeps(80, 100)
        assertEquals(70f, m.levelDb!!.toFloat(), 1f)
    }
    @Test fun `silence is safe`() { val m = LoudnessMeter(); m.onFrame(ShortArray(FRAME_SAMPLES)); assertTrue(m.levelDb!! >= 0) }
    @Test fun `beep starts and finishes`() {
        val b = Beep(); val quiet = IntArray(FRAME_SAMPLES); b.addTo(quiet); assertTrue(quiet.all { it == 0 })
        b.play(); val frames = List(20) { IntArray(FRAME_SAMPLES).also(b::addTo) }
        assertTrue(frames[1].any { it > 5000 }); assertTrue(frames.drop(12).all { f -> f.all { it == 0 } })
    }
}
