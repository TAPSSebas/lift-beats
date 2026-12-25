package app.liftbeats.voice

import java.util.Random
import kotlin.math.*

/** Made-up sounds for tests: a buzzing "voice" with syllables, clanging weights and background noise. */
internal object FakeVoice {
    fun speech(seconds: Int, seed: Int, pitch: Double): FloatArray {
        val r = Random(seed.toLong()); val n = seconds * SAMPLE_RATE; val out = FloatArray(n)
        var phase = 0.0; var at = 0
        while (at < n) {
            val length = SAMPLE_RATE * (12 + r.nextInt(22)) / 100; val hz = pitch * (0.85 + r.nextDouble() * 0.35); val bend = (r.nextDouble() - 0.5) * 0.3
            val f1 = 300 + r.nextInt(500); val f2 = 900 + r.nextInt(1500); val loud = 2500 + r.nextInt(3500)
            for (i in 0 until min(length, n - at)) {
                val t = i / length.toDouble(); val now = hz * (1 + bend * t); phase += now / SAMPLE_RATE
                var v = 0.0; for (h in 1..24) { val f = h * now; v += (exp(-((f - f1) / 150).pow(2)) + 0.6 * exp(-((f - f2) / 250).pow(2)) + 0.03) * sin(2 * PI * h * phase) }
                out[at + i] = (v * loud * sin(PI * t).pow(0.5)).toFloat()
            }
            at += length + SAMPLE_RATE * r.nextInt(if (r.nextInt(6) == 0) 40 else 8) / 100
        }
        return out
    }

    fun clang(seed: Int): FloatArray {
        val r = Random(seed.toLong()); val f = List(12) { 180 + r.nextInt(5000) }; val decay = List(12) { 0.05 + r.nextDouble() * 0.5 }
        return FloatArray(SAMPLE_RATE) { i -> val s = i / SAMPLE_RATE.toDouble()
            (6000 * (f.indices.sumOf { exp(-s / decay[it]) * sin(2 * PI * f[it] * s + it) } + 3 * exp(-s / 0.02) * r.nextGaussian())).toFloat() }
    }

    fun noise(n: Int, db: Float, seed: Long = 5): FloatArray { val r = Random(seed); val g = 32768 * 10f.pow(db / 20); return FloatArray(n) { r.nextGaussian().toFloat() * g } }

    fun FloatArray.frame(i: Int) = ShortArray(FRAME_SAMPLES) { getOrElse(i * FRAME_SAMPLES + it) { 0f }.roundToInt().coerceIn(-32768, 32767).toShort() }
}
