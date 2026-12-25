package app.liftbeats.voice

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * Decides whether an always-open microphone hears someone talking. Silence is not sent, which saves
 * battery and radio time and lets friends' music return to full volume. The limit follows the
 * background noise, so a fan or a gym does not keep it open.
 */
class VoiceGate {
    private var floorDb = START_FLOOR
    private var hang = 0
    private var loudFrames = 0

    /** Whether the last frame itself was a voice, without the time the gate stays open after it. */
    val loud get() = loudFrames > 0

    /** Call once per frame. */
    fun isOpen(pcm: ShortArray): Boolean {
        var sum = 0.0
        for (v in pcm) sum += v.toDouble() * v
        val db = 10 * log10(max(sum / pcm.size, 1.0)) - 90.3
        // Falls fast to a quieter background and rises slowly, so speech does not count as background.
        floorDb = if (db < floorDb) floorDb + (db - floorDb) * 0.2 else min(floorDb + RISE_DB, db)
        floorDb = floorDb.coerceIn(LOWEST_FLOOR, HIGHEST_FLOOR)
        loudFrames = if (db > floorDb + MARGIN_DB && db > MIN_DB) loudFrames + 1 else 0
        // Two frames in a row, so a single click does not open it.
        if (loudFrames >= 2) hang = HANG_FRAMES else if (hang > 0) hang--
        return hang > 0
    }

    fun reset() { hang = 0; loudFrames = 0 }

    companion object {
        /** Frames kept from before the gate opened, so the first sound of a word is not lost. */
        const val LEAD_FRAMES = 3
        internal const val HANG_FRAMES = 30 // 0.6 seconds: longer than the pauses inside a sentence.
        private const val MARGIN_DB = 9.0
        private const val MIN_DB = -58.0
        private const val RISE_DB = 0.02 // Per frame: 1 dB a second.
        private const val START_FLOOR = -60.0
        private const val LOWEST_FLOOR = -75.0
        private const val HIGHEST_FLOOR = -30.0
    }
}
