package app.liftbeats.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceLevelTest {
    private fun level(rms: Int) = voiceLevel(IntArray(FRAME_SAMPLES) { if (it % 2 == 0) rms else -rms })

    @Test fun `silence and faint noise stay flat`() { assertEquals(0f, level(0), 0f); assertEquals(0f, level(60), 0f) }
    @Test fun `louder voices give higher waves`() {
        val levels = listOf(200, 800, 2500, 6000).map(::level)
        assertEquals(levels.sorted(), levels); assertEquals(4, levels.toSet().size)
        assertTrue("$levels", levels.first() > 0f && levels[2] in 0.6f..0.9f)
    }
    @Test fun `several loud friends cannot exceed the top`() = assertEquals(1f, level(120_000), 0f)
}
