package app.liftbeats.voice

import app.liftbeats.voice.FakeVoice.frame
import org.junit.Assert.*
import org.junit.Test

class VoicesOnlyTest {
    private fun open(sound: FloatArray, voicesOnly: Boolean) = VoiceGate().apply { this.voicesOnly = voicesOnly }.let { g -> List(sound.size / FRAME_SAMPLES) { g.isOpen(sound.frame(it)) } }

    @Test fun `voices high and low still get through`() {
        for ((seed, pitch) in listOf(1 to 95.0, 2 to 130.0, 3 to 210.0, 4 to 270.0)) {
            val v = FakeVoice.speech(12, seed, pitch); val bg = FakeVoice.noise(v.size, -52f); val g = open(FloatArray(v.size) { v[it] + bg[it] }, true)
            val sent = BooleanArray(g.size); g.forEachIndexed { i, o -> if (o) for (k in 0..VoiceGate.LEAD_FRAMES) if (i >= k) sent[i - k] = true }
            val spoken = g.indices.filter { levelDb(v.frame(it)) > -40 }
            assertTrue("$pitch Hz: ${spoken.count { sent[it] }} of ${spoken.size}", spoken.count { sent[it] } > spoken.size * 0.95)
        }
    }
    @Test fun `most weights being put down stay out`() {
        var before = 0; var now = 0
        for (seed in 1..40) {
            val c = FakeVoice.clang(seed); val bg = FakeVoice.noise(SAMPLE_RATE * 2, -52f); val x = FloatArray(bg.size) { bg[it] + (c.getOrNull(it - SAMPLE_RATE) ?: 0f) }
            if (open(x, false).any { it }) before++; if (open(x, true).any { it }) now++
        }
        assertEquals("without the filter they all get through", 40, before); assertTrue("$now of 40 got through", now <= 12)
    }
}
