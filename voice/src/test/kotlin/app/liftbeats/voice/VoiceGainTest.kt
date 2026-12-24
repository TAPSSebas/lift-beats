package app.liftbeats.voice

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class VoiceGainTest {
    private fun tone(peak: Int) = ShortArray(FRAME_SAMPLES) { (peak * sin(2 * PI * 440 * it / SAMPLE_RATE)).toInt().toShort() }
    private fun ShortArray.peak() = maxOf { abs(it.toInt()) }
    private fun settled(db: Int, peak: Int) = VoiceGain(-20..20).also { it.db = db }.let { g ->
        repeat(60) { g.apply(tone(peak)) }
        tone(peak).also(g::apply)
    }

    @Test fun `zero changes nothing`() = assertArrayEquals(tone(32_000), settled(0, 32_000))
    @Test fun `boost and cut reach the chosen level`() {
        assertEquals(10_000.0, settled(20, 1_000).peak().toDouble(), 150.0)
        assertEquals(1_000.0, settled(-20, 10_000).peak().toDouble(), 30.0)
    }
    @Test fun `a sudden shout is limited, not clipped`() {
        val g = VoiceGain(-20..20).also { it.db = 20 }
        repeat(60) { g.apply(tone(500)) }
        val shout = tone(20_000).also(g::apply)
        assertTrue("${shout.peak()}", shout.peak() in 20_000..30_001)
        // Clipping would leave a flat run of samples at the maximum.
        assertTrue(shout.count { abs(it.toInt()) > 32_000 } == 0)
    }
    @Test fun `a boost never makes a loud voice quieter`() = assertEquals(32_000, settled(20, 32_000).peak(), 20)
    @Test fun `returning to zero restores the original`() {
        val g = VoiceGain(-20..20).also { it.db = 12 }
        repeat(60) { g.apply(tone(1_000)) }
        g.db = 0; repeat(60) { g.apply(tone(1_000)) }
        assertArrayEquals(tone(1_000), tone(1_000).also(g::apply))
    }
    @Test fun `values outside the range are limited`() { assertEquals(20, VoiceGain(-20..20).also { it.db = 99 }.db) }

    private fun assertEquals(expected: Int, actual: Int, within: Int) = assertEquals(expected.toDouble(), actual.toDouble(), within.toDouble())
}
