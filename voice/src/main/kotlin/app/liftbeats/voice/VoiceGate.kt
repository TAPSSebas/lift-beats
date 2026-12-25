package app.liftbeats.voice

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/** Level of a frame in dB, where 0 is the loudest a phone can record. */
internal fun levelDb(pcm: ShortArray): Float {
    var sum = 0.0
    for (v in pcm) sum += v.toDouble() * v
    return (10 * log10(max(sum / pcm.size, 1.0)) - 90.3).toFloat()
}

/**
 * Decides whether an always-open microphone hears someone talking. Silence is not sent, which saves
 * battery and radio time and lets friends' music return to full volume. The limit follows the
 * background noise, so a fan or a gym does not keep it open.
 */
class VoiceGate {
    /** Only opens for voices, not for every loud sound. */
    @Volatile var voicesOnly = false

    private val detector = VoiceDetector()
    private var floorDb = START_FLOOR
    private var hang = 0
    private var loudFrames = 0
    private var sinceVoice = NEVER
    private var voiceFrames = 0

    /** Whether the last frame itself was a voice, without the time the gate stays open after it. */
    val loud get() = loudFrames > 0

    /** Call once per frame. */
    fun isOpen(pcm: ShortArray, db: Float = levelDb(pcm)): Boolean {
        // Falls fast to a quieter background and rises slowly, so speech does not count as background.
        floorDb = if (db < floorDb) floorDb + (db - floorDb) * 0.2f else min(floorDb + RISE_DB, db)
        floorDb = floorDb.coerceIn(LOWEST_FLOOR, HIGHEST_FLOOR)
        loudFrames = if (db > floorDb + MARGIN_DB && db > MIN_DB) loudFrames + 1 else 0
        if (voicesOnly) {
            detector.onFrame(pcm, db)
            if (detector.voice && loudFrames > 0) { sinceVoice = 0; voiceFrames++ } else if (sinceVoice < NEVER) sinceVoice++
        }
        // Two frames in a row, so a single click does not open it. Hissing sounds inside a word have no pitch.
        if (loudFrames >= 2 && (!voicesOnly || sinceVoice <= WORD_FRAMES)) {
            // A sound that was only briefly like a voice closes sooner.
            hang = if (!voicesOnly || voiceFrames >= SURE_FRAMES) HANG_FRAMES else SHORT_FRAMES
        } else if (hang > 0) hang--
        if (hang == 0) voiceFrames = 0
        return hang > 0
    }

    fun reset() { hang = 0; loudFrames = 0; sinceVoice = NEVER; voiceFrames = 0; detector.reset() }

    companion object {
        /** Frames kept from before the gate opened, so the first sound of a word is not lost. */
        const val LEAD_FRAMES = 6
        internal const val HANG_FRAMES = 30 // 0.6 seconds: longer than the pauses inside a sentence.
        private const val WORD_FRAMES = 10
        private const val SURE_FRAMES = 6
        private const val SHORT_FRAMES = 15
        private const val NEVER = 1000
        private const val MARGIN_DB = 9f
        private const val MIN_DB = -58f
        private const val RISE_DB = 0.02f // Per frame: 1 dB a second.
        private const val START_FLOOR = -60f
        private const val LOWEST_FLOOR = -75f
        private const val HIGHEST_FLOOR = -30f
    }
}
