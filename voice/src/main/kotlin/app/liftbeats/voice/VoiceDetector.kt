package app.liftbeats.voice

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Tells a voice from other sounds by its pitch. Vocal cords repeat 75 to 400 times a second, and
 * everything in a voice, deep or bright, repeats along with them. The parts of a clanging weight each
 * ring at a pitch of their own, start at full volume, and die away.
 */
class VoiceDetector {
    private val deep = FloatArray(KEEP + MAX_LAG)
    private val bright = FloatArray(KEEP + MAX_LAG)
    private val poles = FloatArray(5)
    private var lastLag = 0
    private var before = -90f
    private var run = 0
    private var falling = 0

    /** How strongly the deep and the bright part of the last frame repeated at the same pitch, from 0 to 1. */
    var deepMatch = 0f; private set
    var brightMatch = 0f; private set

    /** True once a pitch has lasted long enough to be a voice. */
    val voice get() = run >= VOICE_FRAMES && falling < run

    /** Call once per frame. [db] is the level of the frame. */
    fun onFrame(pcm: ShortArray, db: Float) {
        deep.copyInto(deep, 0, NEW); bright.copyInto(bright, 0, NEW)
        val p = poles
        var at = deep.size - NEW
        for (i in pcm.indices) {
            p[0] += WIDE * (pcm[i] - p[0]); p[1] += WIDE * (p[0] - p[1])
            p[2] += LOW * (p[1] - p[2]); p[3] += LOW * (p[2] - p[3])
            p[4] += LOW * (p[3] - p[4])
            // Neither part has anything left above 4000 Hz, so one sample in six is enough.
            if (i % DOWN == DOWN - 1) { deep[at] = p[4]; bright[at] = p[1] - p[2]; at++ }
        }
        var best = 0f
        var lag = 0
        for (l in MIN_LAG..MAX_LAG step 2) { val r = match(deep, l, 2); if (r > best + 0.02f) { best = r; lag = l } }
        deepMatch = best
        brightMatch = 0f
        if (lag > 0) for (l in lag - 2..lag + 2) brightMatch = max(brightMatch, match(bright, l.coerceIn(MIN_LAG, MAX_LAG), 1))
        val pitched = best > DEEP && brightMatch > BRIGHT
        // A pitch glides. A jump means that the match was a coincidence.
        val glides = lastLag > 0 && lag in (lastLag * 0.8f).toInt()..(lastLag * 1.25f).toInt() + 1
        run = if (!pitched) 0 else if (glides) run + 1 else 1
        falling = if (run <= 1) 0 else if (db < before - 0.4f) falling + 1 else falling
        lastLag = if (pitched) lag else 0
        before = db
    }

    private fun match(x: FloatArray, lag: Int, step: Int): Float {
        var xy = 0f; var xx = 0f; var yy = 0f
        for (i in MAX_LAG until x.size step step) { val a = x[i]; val b = x[i - lag]; xy += a * b; xx += a * a; yy += b * b }
        return xy / sqrt(max(xx, 1f) * max(yy, 1f))
    }

    fun reset() { deep.fill(0f); bright.fill(0f); poles.fill(0f); run = 0; falling = 0; lastLag = 0; before = -90f }

    private companion object {
        const val DOWN = 6 // To 8000 samples a second.
        const val NEW = FRAME_SAMPLES / DOWN
        const val MIN_LAG = 20 // 400 Hz
        const val MAX_LAG = 106 // 75 Hz
        const val KEEP = NEW * 2
        const val WIDE = 0.36f // About 3500 Hz.
        const val LOW = 0.1f // About 800 Hz.
        const val DEEP = 0.85f
        const val BRIGHT = 0.7f
        const val VOICE_FRAMES = 3
    }
}
