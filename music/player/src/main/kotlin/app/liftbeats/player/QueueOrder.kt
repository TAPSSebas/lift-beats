package app.liftbeats.player

import app.liftbeats.library.Song
import java.util.Random

/**
 * The play queue. Shuffling really reorders what comes next, so the queue on screen is always the
 * order that will be played. [normal] remembers the order from before shuffling.
 */
data class QueueOrder(val songs: List<Song> = emptyList(), val index: Int = 0, val normal: List<String>? = null) {
    val shuffled get() = normal != null

    fun shuffle(random: Random = Random()): QueueOrder {
        if (songs.isEmpty()) return this
        val current = songs[index]
        return QueueOrder(listOf(current) + (songs - current).shuffled(random), 0, normal ?: songs.map { it.id })
    }

    /** Back to the original order. Songs added since then go at the end. */
    fun unshuffle(): QueueOrder {
        val order = normal ?: return this
        val current = songs.getOrNull(index)
        val place = order.withIndex().associate { it.value to it.index }
        val sorted = songs.sortedBy { place[it.id] ?: Int.MAX_VALUE }
        return QueueOrder(sorted, sorted.indexOf(current).coerceAtLeast(0), null)
    }
}
