package app.liftbeats.voice

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Short pips, mixed only into this phone's output and never sent to friends. */
internal class Beep(private val sound: ShortArray = SOUND) {
    private val requested = AtomicBoolean(false)
    private var position = sound.size

    fun play() = requested.set(true)

    /** Adds the next slice to [mix]. */
    fun addTo(mix: IntArray) {
        if (requested.getAndSet(false) && position >= sound.size) position = 0
        val n = min(mix.size, sound.size - position)
        for (i in 0 until n) mix[i] += sound[position + i].toInt()
        position += n
    }

    companion object {
        private fun pip(hz: Int, ms: Int, loud: Int) = ShortArray(SAMPLE_RATE * ms / 1000) {
            val fade = min(1.0, min(it, SAMPLE_RATE * ms / 1000 - 1 - it) / 240.0) // Avoids clicks.
            (loud * fade * sin(2 * PI * hz * it / SAMPLE_RATE)).toInt().toShort()
        }
        /** Talking too loud. */
        val SOUND = pip(1_400, 90, 11_000).let { it + ShortArray(SAMPLE_RATE * 60 / 1000) + it }
        /** The microphone went on or off without a look at the screen: up for on, down for off. */
        val ON = pip(600, 50, 5_000) + pip(900, 60, 5_000)
        val OFF = pip(900, 50, 5_000) + pip(600, 60, 5_000)
    }
}
