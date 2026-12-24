package app.liftbeats.voice

import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.pow

class VoiceGateTest {
    private val random = Random(1)
    private fun noise(db: Double) = ShortArray(FRAME_SAMPLES) { (random.nextGaussian() * 32768 * 10.0.pow(db / 20)).toInt().coerceIn(-32768, 32767).toShort() }
    private fun VoiceGate.run(frames: Int, db: Double) = List(frames) { isOpen(noise(db)) }

    @Test fun `silence stays closed and speech opens within two frames`() {
        val g = VoiceGate(); assertTrue(g.run(200, -65.0).none { it })
        assertEquals(listOf(false, true, true), g.run(3, -25.0))
    }
    @Test fun `short pauses do not cut a sentence but silence closes it`() {
        val g = VoiceGate(); g.run(100, -65.0); g.run(50, -25.0)
        assertTrue("0.4 s pause", g.run(20, -65.0).all { it }); g.run(20, -25.0)
        assertFalse(g.run(40, -65.0).last())
    }
    @Test fun `steady gym noise closes it and louder speech still opens it`() {
        val g = VoiceGate(); assertFalse("a fan stops counting as speech", g.run(50 * 40, -40.0).last())
        assertTrue(g.run(5, -22.0).last())
    }
    @Test fun `long speech with natural pauses is not taken for background`() {
        val g = VoiceGate(); g.run(100, -60.0)
        repeat(60) { assertTrue("second $it", g.run(40, -25.0).drop(2).all { it }); g.run(12, -55.0) }
    }
    @Test fun `one click does not open it`() { val g = VoiceGate(); g.run(50, -65.0); assertFalse(g.isOpen(noise(-10.0))); assertFalse(g.isOpen(noise(-65.0))) }
}
