package app.liftbeats.voice

import kotlin.math.pow

/** How much quieter your own music gets while a friend talks. */
data class DuckSettings(val enabled: Boolean = true, val reductionDb: Int = 10) {
    /** The player volume (0 to 1) to use while a friend talks. */
    val volume: Float get() = if (enabled) 10f.pow(-reductionDb.coerceIn(RANGE) / 20f) else 1f

    companion object {
        /** Below 3 dB the change is hard to hear; at 30 dB the music is nearly gone. */
        val RANGE = 3..30
    }
}
