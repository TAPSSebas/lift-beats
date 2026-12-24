package app.liftbeats.voice

import kotlin.math.abs
import kotlin.math.pow

/**
 * Makes a voice louder or quieter. A boost backs off on loud peaks, because
 * cutting the tops off the sound wave would make the voice crackle.
 */
class VoiceGain(private val range: IntRange) {
    @Volatile var db: Int = 0
        set(value) { field = value.coerceIn(range) }

    private var current = 1f

    /** Changes [pcm] in place. Call once per frame. */
    fun apply(pcm: ShortArray) {
        val wanted = 10f.pow(db / 20f)
        if (db == 0 && current == 1f) return
        var peak = 1
        for (v in pcm) peak = maxOf(peak, abs(v.toInt()))
        // Never below 1, so a boost cannot end up quieter than the original.
        val room = (CEILING / peak).coerceAtLeast(1f)
        val from = minOf(current, room)
        val to = minOf(wanted, room, from * RECOVERY)
        // Sliding to the new level within the frame avoids clicks.
        for (i in pcm.indices) {
            val g = from + (to - from) * (i + 1) / pcm.size
            pcm[i] = (pcm[i] * g).toInt().coerceIn(-32768, 32767).toShort()
        }
        current = to
    }

    companion object {
        /** The user's own microphone. */
        val MIC = -20..30
        /** Friends' voices. */
        val FRIENDS = -20..20
        private const val CEILING = 30_000f
        private const val RECOVERY = 1.12f // About 1 dB per frame.
    }
}
