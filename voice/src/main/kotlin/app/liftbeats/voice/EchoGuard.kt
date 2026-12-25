package app.liftbeats.voice

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Stops the echo between people who stand close together with open microphones. One voice then reaches
 * two phones, and the second phone sends it back to its owner. This compares what the own microphone
 * heard with what friends send. When both hold the same voice, the friend is nearby, and from then on
 * only the microphone that hears a voice best counts. Friends further away are left alone.
 *
 * The microphone and playback threads both use it.
 */
class EchoGuard {
    @Volatile var enabled = true

    private class Friend {
        val bands = FloatArray(SIZE * BANDS)
        val level = FloatArray(SIZE) { SILENT }
        val split = Split()
        var count = 0
        var lag = 0
        var guess = 0
        var hits = 0
        var near = 0
        /** Usual difference between their microphone and ours while we talk, and while they do. */
        var ours = -8f
        var theirs = 8f
        val middle get() = (ours + theirs) / 2
    }

    /** Splits sound into bands, because the melody of a voice is more recognisable than its loudness. */
    private class Split {
        private val low = FloatArray(BANDS)
        private val slow = FloatArray(BANDS) { LOWEST }
        fun into(pcm: ShortArray, out: FloatArray, at: Int) {
            for (k in 0 until BANDS) out[at + k] = 0f
            for (v in pcm) {
                var below = 0f
                for (k in 0 until BANDS) {
                    low[k] += EDGES[k] * (v - low[k])
                    val part = low[k] - below
                    below = low[k]
                    out[at + k] += part * part
                }
            }
            for (k in 0 until BANDS) {
                val db = max(10 * log10(max(out[at + k] / pcm.size, 1f)) - FULL_SCALE, LOWEST)
                // Only the quick changes inside words count. That someone starts or stops says little.
                slow[k] += FOLLOW * (db - slow[k])
                out[at + k] = db - slow[k]
            }
        }
    }

    private val mine = FloatArray(SIZE * BANDS)
    private val myLevel = FloatArray(SIZE) { SILENT }
    private val split = Split()
    private var count = 0
    private var floor = -60f
    private val friends = HashMap<Int, Friend>()

    /** Call when the microphone opens, because what it heard before no longer lines up. */
    @Synchronized fun micOpened() { count = 0; myLevel.fill(SILENT) }

    /** Call with every microphone frame. True when it is mostly the voice of a nearby friend. */
    @Synchronized
    fun onMic(pcm: ShortArray, db: Float): Boolean {
        val at = count % SIZE
        split.into(pcm, mine, at * BANDS)
        myLevel[at] = db
        count++
        floor = if (db < floor) floor + (db - floor) * 0.2f else floor + 0.02f
        if (!enabled) return false
        for (f in friends.values) {
            if (f.near == 0) continue
            // Their packets come a little later than their voice, so look at how loud they just were.
            val loudest = f.last(ACTIVE)
            if (loudest > SILENT && loudest - max(db, last(3)) > (f.middle + f.theirs) / 2) return true
        }
        return false
    }

    /**
     * Call once per played frame for every friend, with null while nothing comes in. [db] is what their
     * microphone heard. True when it is mostly the own voice coming back.
     */
    @Synchronized
    fun onFriend(id: Int, pcm: ShortArray?, db: Float): Boolean {
        val f = friends.getOrPut(id) { Friend() }
        val at = f.count % SIZE
        if (pcm != null) f.split.into(pcm, f.bands, at * BANDS)
        f.level[at] = if (pcm == null) SILENT else db
        f.count++
        if (f.near > 0) f.near--
        if (!enabled) return false
        if (f.count % EVERY == 0 && count > WINDOW + LAGS.last) compare(f)
        if (pcm == null || f.near == 0 || count < f.lag + SLACK) return false
        var heard = SILENT
        for (i in -SLACK..SLACK) heard = max(heard, myLevel[(count - 1 - f.lag - i).coerceIn(0, count - 1) % SIZE])
        return heard > floor + 8 && f.last(2) - heard < (f.middle + f.ours) / 2
    }

    private fun Friend.last(n: Int): Float {
        var m = SILENT
        for (i in 1..minOf(n, count)) m = max(m, level[(count - i) % SIZE])
        return m
    }
    private fun last(n: Int): Float { var m = SILENT; for (i in 1..minOf(n, count)) m = max(m, myLevel[(count - i) % SIZE]); return m }

    /** Looks for the last second of a friend's sound in what the own microphone heard shortly before. */
    private fun compare(f: Friend) {
        if (f.count < WINDOW) return
        var active = 0
        for (i in 1..WINDOW) if (f.level[(f.count - i) % SIZE] > SILENT) active++
        if (active < WINDOW * 0.7) return
        var best = 0f
        var bestLag = 0
        for (lag in LAGS) { val r = match(f, lag, active); if (r > best) { best = r; bestLag = lag } }
        if (best < ALIKE) { f.hits = 0; return }
        f.hits = if (f.hits > 0 && bestLag in f.guess - 2..f.guess + 2) f.hits + 1 else 1
        f.guess = bestLag
        // One match may be chance. The same delay for longer than the window itself is not.
        if (f.hits < PROOF && !(f.near > 0 && bestLag in f.lag - 3..f.lag + 3)) return
        f.near = REMEMBER
        f.lag = bestLag
        learn(f)
    }

    private fun match(f: Friend, lag: Int, n: Int): Float {
        var xy = 0f; var xx = 0f; var yy = 0f
        for (k in 0 until BANDS) {
            var sx = 0f; var sy = 0f; var sxy = 0f; var sxx = 0f; var syy = 0f
            for (i in 1..WINDOW) {
                val p = (f.count - i) % SIZE
                if (f.level[p] <= SILENT) continue
                val x = f.bands[p * BANDS + k]
                val y = mine[(count - i - lag) % SIZE * BANDS + k]
                sx += x; sy += y; sxy += x * y; sxx += x * x; syy += y * y
            }
            xy += sxy - sx * sy / n; xx += sxx - sx * sx / n; yy += syy - sy * sy / n
        }
        return xy / sqrt(max(xx * yy, 1f))
    }

    /** Microphones differ, so the levels that belong to either person are learned while they talk. */
    private fun learn(f: Friend) {
        var sum = 0f
        var n = 0
        val loud = f.last(WINDOW) - 12
        for (i in 1..WINDOW) {
            val t = f.level[(f.count - i) % SIZE]
            if (t > loud) { sum += t - myLevel[(count - i - f.lag) % SIZE]; n++ }
        }
        if (n == 0) return
        val d = sum / n
        if (d < f.middle) f.ours += (d - f.ours) * 0.5f else f.theirs += (d - f.theirs) * 0.5f
    }

    private companion object {
        const val SIZE = 256
        const val BANDS = 5
        /** One-pole filters at about 300, 700, 1500, 3000 and 6000 Hz. */
        val EDGES = floatArrayOf(0.039f, 0.088f, 0.18f, 0.32f, 0.54f)
        const val FOLLOW = 0.3f
        const val FULL_SCALE = 90.3f
        const val LOWEST = -70f
        const val SILENT = -120f
        const val WINDOW = 50 // One second.
        const val EVERY = 10
        val LAGS = 2..60 // Up to 1.2 seconds later.
        const val SLACK = 4
        const val ACTIVE = 6
        /** Copies of one voice score about 0.85 here, and different voices about 0.2. */
        const val ALIKE = 0.62f
        const val PROOF = 5
        const val REMEMBER = 50 * 60 // One minute.
    }
}
