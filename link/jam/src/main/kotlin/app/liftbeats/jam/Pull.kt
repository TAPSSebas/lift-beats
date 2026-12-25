package app.liftbeats.jam

import java.util.BitSet
import kotlin.math.min

/**
 * Fetches one file in numbered parts over a connection that may lose, delay or reorder them. It asks
 * for a few parts at a time, for more when that goes well, and for fewer when parts go missing.
 */
internal class Pull(val song: JamSong, private val into: JamFiles.Incoming, val from: String?, private val ask: (IntArray) -> Unit) {
    private val parts = partsOf(song.size)
    private val have = BitSet(parts)
    private val asked = LinkedHashMap<Int, Long>()
    private val again = HashSet<Int>()
    private var window = MIN_WINDOW
    private var climbing = true
    private var rtt = 100.0
    private var lastCut = 0L
    /** The sender may still be fetching the file itself, and then has only the first parts. */
    private var available = parts
    private var pausedUntil = 0L
    var lastNews = jamNow(); private set

    val percent get() = min(99, have.cardinality() * 100 / parts)
    val complete get() = have.cardinality() == parts
    val availableHere get() = have.nextClearBit(0)
    fun has(part: Int) = part in 0 until parts && have[part]
    fun read(part: Int, into: ByteArray, length: Int) = this.into.read(part.toLong() * PART, into, length)

    /** [data] holds the part from [offset] on. */
    fun onPart(part: Int, data: ByteArray, offset: Int, now: Long) {
        if (part !in 0 until parts || data.size - offset != lengthOf(song.size, part)) return
        val sent = asked.remove(part)
        if (have[part]) return
        into.write(part.toLong() * PART, data, offset)
        have.set(part)
        lastNews = now
        if (sent != null && part !in again) rtt += ((now - sent) - rtt) * 0.125
        window = min(MAX_WINDOW, window + if (climbing) 1.0 else 1 / window)
    }

    fun onWait(count: Int, now: Long) {
        available = count.coerceIn(0, parts)
        asked.keys.removeAll { it >= available }
        pausedUntil = now + 150
    }

    fun tick(now: Long) {
        val limit = (rtt * 3).toLong().coerceIn(200, 3_000)
        val late = asked.filterValues { now - it > limit }.keys.toList()
        if (late.isNotEmpty()) {
            late.forEach { asked.remove(it); again += it }
            // Radio loses a few parts at random. Only many at once mean that we ask for too much.
            if (late.size * 6 > asked.size + late.size && now - lastCut > limit) { window = (window * 0.7).coerceAtLeast(MIN_WINDOW); climbing = false; lastCut = now }
        }
        if (now >= pausedUntil && available < parts) available = parts // See whether there is more by now.
        val room = window.toInt() - asked.size
        // Asking for one part at a time would double the traffic, except when nothing else is on its way.
        if (room < 1 || (room < window / 4 && asked.isNotEmpty())) return
        val next = ArrayList<Int>()
        var p = have.nextClearBit(0)
        while (p < available && next.size < min(room, MAX_ASK)) {
            if (p !in asked) next += p
            p = have.nextClearBit(p + 1)
        }
        if (next.isEmpty()) return
        next.forEach { asked[it] = now }
        ask(next.toIntArray())
    }

    fun finish() = into.finish()
    fun cancel() = into.cancel()

    companion object {
        const val PART = 1200
        const val MAX_ASK = 32
        private const val MIN_WINDOW = 8.0
        private const val MAX_WINDOW = 40.0
        fun partsOf(size: Long) = ((size + PART - 1) / PART).toInt()
        fun lengthOf(size: Long, part: Int) = min(PART.toLong(), size - part.toLong() * PART).toInt()
    }
}
