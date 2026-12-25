package app.liftbeats.workout

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** What one person shares: this week's training, and estimated one-rep maxes in kilograms. Nothing else ever leaves the phone. */
data class Score(val name: String, val workouts: Int, val volumeKg: Int, val benchKg: Int, val squatKg: Int, val deadliftKg: Int) {
    val totalKg get() = benchKg + squatKg + deadliftKg
}

enum class Ranking(val label: String, val value: (Score) -> Int) {
    WEEK("This week", { it.volumeKg }), TOTAL("Total", { it.totalKg }), BENCH("Bench", { it.benchKg }), SQUAT("Squat", { it.squatKg }), DEADLIFT("Deadlift", { it.deadliftKg })
}

/**
 * The leaderboard of one room. It exists only while the room is open and is never saved. Everybody
 * repeats their own score every few seconds, the host passes the list on, and whoever stops sharing
 * disappears from it. Not thread-safe.
 */
class Board(private val hosting: Boolean, private val send: (ByteArray, String?) -> Unit) {
    private class Seen(val score: Score, val at: Long)

    private val guests = HashMap<String, Seen>()
    private var list = emptyList<Score>()
    private var listAt = 0L
    /** Null while the user does not share. */
    var mine: Score? = null

    /** Everyone who shares, without this person. */
    fun others(now: Long): List<Score> = when {
        hosting -> guests.values.filter { now - it.at < GONE_MS }.map { it.score }
        now - listAt < GONE_MS -> list
        else -> emptyList()
    }

    /** Call every [EVERY_MS]. */
    fun tick(now: Long) {
        if (!hosting) { mine?.let { send(encode(SCORE, listOf(it)), null) }; return }
        guests.values.removeAll { now - it.at >= GONE_MS }
        // Everyone gets a list without themself, because names need not be unique.
        for (to in everyone) send(encode(LIST, listOfNotNull(mine) + guests.filterKeys { it != to }.values.map { it.score }), to)
    }

    /** Host only: the lasting ids of the guests, learned from any message they send. */
    private val everyone = LinkedHashSet<String>()
    fun met(id: String) { everyone += id }

    /** True when the message was for the leaderboard. */
    fun onMessage(from: String?, data: ByteArray, now: Long): Boolean {
        if (data.isEmpty() || data[0] != MARK) return false
        val (kind, scores) = decode(data) ?: return true
        if (hosting && from != null) { met(from); if (kind == SCORE) scores.firstOrNull()?.let { guests[from] = Seen(it, now) } }
        if (!hosting && kind == LIST) { list = scores; listAt = now }
        return true
    }

    /** Guests who do not share still say hello, so that the host knows to send them the list. */
    fun hello() { if (!hosting) send(encode(HELLO, emptyList()), null) }

    companion object {
        const val EVERY_MS = 5_000L
        private const val GONE_MS = 16_000L
        /** First byte of every message. The shared queue uses low numbers. */
        const val MARK: Byte = 0x4C
        private const val SCORE = 1
        private const val LIST = 2
        private const val HELLO = 3

        internal fun encode(kind: Int, scores: List<Score>): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).run {
                writeByte(MARK.toInt()); writeByte(kind); writeByte(scores.size)
                for (s in scores) { writeUTF(s.name.take(Log.MAX_NAME)); for (v in listOf(s.workouts, s.volumeKg, s.benchKg, s.squatKg, s.deadliftKg)) writeInt(v) }
            }
            return out.toByteArray()
        }

        internal fun decode(p: ByteArray): Pair<Int, List<Score>>? = try {
            DataInputStream(ByteArrayInputStream(p, 1, p.size - 1)).run {
                val kind = readUnsignedByte()
                kind to List(readUnsignedByte().coerceAtMost(8)) { Score(readUTF().take(Log.MAX_NAME), n(), n(), n(), n(), n()) }
            }
        } catch (_: IOException) { null }

        private fun DataInputStream.n() = readInt().coerceIn(0, 10_000_000)
    }
}
