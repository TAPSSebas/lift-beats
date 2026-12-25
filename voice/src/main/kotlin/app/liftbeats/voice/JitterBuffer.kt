package app.liftbeats.voice

import app.liftbeats.link.VoiceFrame
import java.util.TreeMap

/**
 * Smooths uneven packet arrival for one speaker. The network thread calls [push]; the playback
 * thread calls [pop] once per frame. Delay grows after gaps and shrinks after a calm spell.
 */
class JitterBuffer(private val minDepth: Int = 2, private val maxDepth: Int = 10) {
    sealed interface Out {
        data object Silence : Out
        class Play(val frame: VoiceFrame) : Out
        /** [next] is the following frame if it has arrived, letting Opus recover the lost one. */
        class Lost(val next: VoiceFrame?) : Out
    }

    private val frames = TreeMap<Int, VoiceFrame>()
    private var playing = false
    private var expected = 0
    private var misses = 0
    private var calm = 0
    private var waited = 0
    private var window = 0
    private var spare = Int.MAX_VALUE
    private var target = minDepth + 1

    var played = 0L; private set
    var lost = 0L; private set
    @get:Synchronized val depth get() = frames.size
    @get:Synchronized val targetDepth get() = target

    @Synchronized
    fun push(f: VoiceFrame) {
        // A big jump backwards means the sender restarted its counter.
        if (playing && f.seq < expected) {
            if (expected - f.seq < RESTART_GAP) { grow(); return }
            reset()
        }
        frames[f.seq] = f
        while (frames.size > MAX_FRAMES) frames.pollFirstEntry()
    }

    @Synchronized
    fun pop(): Out {
        if (!playing) {
            if (frames.isEmpty()) return Out.Silence
            waited++
            // A very short burst never fills the buffer, so do not wait for ever.
            if (frames.size < target && waited <= target && !frames.lastEntry()!!.value.last) return Out.Silence
            playing = true
            expected = frames.firstKey()
        }
        // Fell behind, for example after a stall: skip ahead rather than stay late.
        if (frames.size > target + SLACK) {
            while (frames.size > target) frames.pollFirstEntry()
            expected = frames.firstKey()
        }
        val f = frames.remove(expected)
        if (f != null) {
            expected++
            misses = 0
            played++
            if (++calm > CALM_FRAMES) { calm = 0; if (target > minDepth) target-- }
            // Waiting for late voice adds delay. Once it is not needed any more, give it back a little at a time.
            spare = minOf(spare, frames.size)
            if (++window >= WINDOW_FRAMES) {
                if (spare > target && frames.remove(expected)?.last == false) expected++
                window = 0
                spare = Int.MAX_VALUE
            }
            if (f.last) reset()
            return Out.Play(f)
        }
        if (++misses > MAX_MISSES) {
            // The speaker went quiet and the end marker was lost, or the link dropped.
            reset()
            return Out.Silence
        }
        calm = 0
        // Nothing has arrived, so this frame is probably late. Fill the gap but keep waiting for it.
        if (frames.isEmpty()) { grow(); return Out.Lost(null) }
        lost++
        expected++
        return Out.Lost(frames[expected])
    }

    private fun grow() { calm = 0; if (target < maxDepth) target++ }

    private fun reset() { playing = false; misses = 0; waited = 0; window = 0; spare = Int.MAX_VALUE }

    private companion object {
        const val SLACK = 5
        const val MAX_MISSES = 10
        const val MAX_FRAMES = 50
        const val CALM_FRAMES = 500
        const val WINDOW_FRAMES = 50
        const val RESTART_GAP = 250
    }
}
