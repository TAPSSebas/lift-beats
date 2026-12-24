package app.liftbeats.voice

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.roundToInt

data class LoudnessSettings(
    /** When false nothing is measured and nothing beeps. */
    val enabled: Boolean = true,
    val limitDb: Int = 80,
    /** Added to the estimate, so it can be matched to a real sound level meter. */
    val calibrationDb: Int = 0,
) {
    companion object {
        val LIMITS = 50..100
        val CALIBRATION = -30..30
    }
}

/**
 * Estimates how loudly the user is talking and decides when to warn. The dB value is an estimate:
 * it relies on Android's recommended microphone level (90 dB gives an RMS of 2500), which phones
 * only roughly follow, and it depends on the distance to the microphone.
 */
class LoudnessMeter(settings: LoudnessSettings = LoudnessSettings()) {
    @Volatile var settings: LoudnessSettings = settings

    /** Latest estimate, or null while not talking or switched off. */
    @Volatile var levelDb: Int? = null; private set

    private var power = 0.0
    private var loudFrames = 0
    private var holdOff = 0

    /** Call once per microphone frame. Returns true when a warning beep should play now. */
    fun onFrame(pcm: ShortArray): Boolean {
        val s = settings
        if (!s.enabled) { reset(); return false }
        var sum = 0.0
        for (v in pcm) sum += v.toDouble() * v
        power += SMOOTHING * (sum / pcm.size - power)
        val db = 10 * log10(power.coerceAtLeast(1.0)) + REFERENCE_DB + s.calibrationDb
        levelDb = db.roundToInt().coerceAtLeast(0)

        // The beep itself can leak into the microphone, so ignore the level until it has passed.
        if (holdOff > 0) { holdOff--; loudFrames = 0; return false }
        loudFrames = if (db >= s.limitDb) loudFrames + 1 else 0
        if (loudFrames < LOUD_FRAMES) return false
        loudFrames = 0
        holdOff = HOLD_OFF_FRAMES
        return true
    }

    fun reset() { power = 0.0; loudFrames = 0; holdOff = 0; levelDb = null }

    private companion object {
        val REFERENCE_DB = 90 - 20 * log10(2500.0)
        val SMOOTHING = 1 - exp(-FRAME_MS / 125.0) // The "fast" response of a sound level meter.
        const val LOUD_FRAMES = 200 / FRAME_MS // Ignores coughs and bumps.
        const val HOLD_OFF_FRAMES = 1_500 / FRAME_MS
    }
}
