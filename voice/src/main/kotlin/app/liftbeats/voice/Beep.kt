package app.liftbeats.voice

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Two short pips, mixed only into this phone's output and never sent to friends. */
internal class Beep {
    private val requested = AtomicBoolean(false)
    private var position = SOUND.size

    fun play() = requested.set(true)

    /** Adds the next slice to [mix]. */
    fun addTo(mix: IntArray) {
        if (requested.getAndSet(false) && position >= SOUND.size) position = 0
        val n = min(mix.size, SOUND.size - position)
        for (i in 0 until n) mix[i] += SOUND[position + i].toInt()
        position += n
    }

    private companion object {
        val PIP = ShortArray(SAMPLE_RATE * 90 / 1000) {
            val fade = min(1.0, min(it, SAMPLE_RATE * 90 / 1000 - 1 - it) / 240.0) // Avoids clicks.
            (11_000 * fade * sin(2 * PI * 1_400 * it / SAMPLE_RATE)).toInt().toShort()
        }
        val SOUND = PIP + ShortArray(SAMPLE_RATE * 60 / 1000) + PIP
    }
}
