package app.liftbeats.voice

import app.liftbeats.voice.FakeVoice.frame
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.pow

/** Two people with open microphones, in turns of three seconds. [leak] is how much of one reaches the other's phone. */
class EchoGuardTest {
    private class Phone(on: Boolean) {
        val gate = VoiceGate().apply { voicesOnly = true }; val guard = EchoGuard().apply { enabled = on }
        fun send(mic: ShortArray): Pair<ShortArray, Float>? { val db = levelDb(mic); val friend = guard.onMic(mic, db); return if (gate.isOpen(mic, db) && !friend) mic to db else null }
        fun plays(f: Pair<ShortArray, Float>?) = !guard.onFriend(1, f?.first, f?.second ?: 0f) && f != null
    }
    /** Percentages of the time that people hear their own voice, and each other. */
    private fun talk(leak: Float, on: Boolean, louder: Float = 0f, seed: Int = 11): Pair<Int, Int> {
        val n = SAMPLE_RATE * 40; val turn = SAMPLE_RATE * 3
        val va = FakeVoice.speech(40, seed, 110.0); val vb = FakeVoice.speech(40, seed + 1, 200.0)
        val a = FloatArray(n) { if (it / turn % 2 == 0) va[it] else 0f }; val b = FloatArray(n) { if (it / turn % 2 == 1) vb[it] else 0f }
        val l = if (leak == 0f) 0f else 10f.pow(leak / 20); val g = 10f.pow(louder / 20); val na = FakeVoice.noise(n, -58f, 1); val nb = FakeVoice.noise(n, -58f, 2)
        fun room(x: FloatArray, i: Int) = l * (x.getOrElse(i - 200) { 0f } + 0.4f * x.getOrElse(i - 1500) { 0f } + 0.25f * x.getOrElse(i - 4000) { 0f })
        val micA = FloatArray(n) { a[it] + room(b, it) + na[it] }; val micB = FloatArray(n) { g * (b[it] + room(a, it) + nb[it]) }
        val pa = Phone(on); val pb = Phone(on); val sentA = ArrayList<Pair<ShortArray, Float>?>(); val sentB = ArrayList<Pair<ShortArray, Float>?>()
        var own = 0; var friend = 0; var all = 0
        for (i in 0 until n / FRAME_SAMPLES) {
            sentA += pa.send(micA.frame(i)); sentB += pb.send(micB.frame(i))
            val j = i - 10; if (j < 0) continue
            val atA = pa.plays(sentB[j]); val atB = pb.plays(sentA[j])
            if (i < 500) continue // The first ten seconds are for getting to know each other.
            if (levelDb(a.frame(j)) > -38) { all++; if (atA) own++; if (atB) friend++ }
            if (levelDb(b.frame(j)) > -38) { all++; if (atB) own++; if (atA) friend++ }
        }
        return 100 * own / all to 100 * friend / all
    }

    @Test fun `nearby friends stop hearing themselves`() {
        assertTrue("the echo is real without it", talk(-12f, false).first > 80)
        for (leak in listOf(-10f, -16f)) talk(leak, true).let { (own, friend) -> assertTrue("$leak dB: own voice $own%", own <= 5); assertTrue("$leak dB: friend $friend%", friend >= 85) }
    }
    @Test fun `a much more sensitive microphone is learned`() { talk(-12f, true, louder = 8f).let { (own, friend) -> assertTrue("own $own%", own <= 8); assertTrue("friend $friend%", friend >= 80) } }
    @Test fun `friends far away are left alone`() {
        for (seed in listOf(11, 21, 31, 41)) { val with = talk(0f, true, seed = seed).second; val without = talk(0f, false, seed = seed).second; assertTrue("$with% instead of $without%", with >= without - 1) }
    }
    @Test fun `it can be switched off`() { assertEquals(talk(-12f, false), talk(-12f, false)); assertTrue(talk(-12f, false).second > 93) }
}
