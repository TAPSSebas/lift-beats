package app.liftbeats.settings

import app.liftbeats.voice.Talk
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One day of use. [day] counts days since 1970. */
data class Day(
    val day: Long, val talk: Talk = Talk(), val friendsMs: Long = 0, val rooms: Int = 0, val roomMs: Long = 0,
    val musicMs: Long = 0, val togetherMs: Long = 0, val songs: Int = 0,
) {
    operator fun plus(o: Day) = Day(day, talk + o.talk, friendsMs + o.friendsMs, rooms + o.rooms, roomMs + o.roomMs, musicMs + o.musicMs, togetherMs + o.togetherMs, songs + o.songs)
}

/** Kept on this phone only. Old days are folded into [earlier], so the file stays small. */
data class Stats(val days: List<Day> = emptyList(), val earlier: Day = Day(0), val plays: Map<String, Int> = emptyMap()) {
    val empty get() = days.isEmpty()

    fun add(d: Day): Stats {
        val now = (days.firstOrNull { it.day == d.day } ?: Day(d.day)) + d
        val all = (days.filter { it.day != d.day } + now).sortedBy { it.day }
        val old = all.dropLast(KEEP_DAYS)
        return copy(days = all.takeLast(KEEP_DAYS), earlier = old.fold(earlier) { a, b -> a + b })
    }

    fun played(title: String, artist: String): Stats {
        val key = "$title\n$artist"
        val next = plays + (key to (plays[key] ?: 0) + 1)
        // Room for new favourites: the least played go first.
        return copy(plays = if (next.size <= KEEP_SONGS) next else next.entries.sortedByDescending { if (it.key == key) Int.MAX_VALUE else it.value }.take(KEEP_SONGS / 2).associate { it.key to it.value })
    }

    /** [count] days up to and including [today], or everything with null. */
    fun total(today: Long, count: Int?): Day = days.filter { count == null || it.day in today - count + 1..today }.fold(if (count == null) earlier else Day(0)) { a, b -> a + b }

    /** The most played songs: title, artist and how often. */
    fun favourites(n: Int) = plays.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(n)
        .map { Triple(it.key.substringBefore('\n'), it.key.substringAfter('\n'), it.value) }

    fun toJson(): String = JSONObject().put("days", JSONArray(days.map { it.toJson() })).put("earlier", earlier.toJson()).put("plays", JSONObject(plays as Map<*, *>)).toString()

    companion object {
        const val KEEP_DAYS = 90
        const val KEEP_SONGS = 400

        /** Empty when the file is damaged. */
        fun fromJson(text: String): Stats = try {
            val o = JSONObject(text)
            val p = o.getJSONObject("plays")
            Stats(o.getJSONArray("days").let { a -> List(a.length()) { day(a.getJSONArray(it)) } }, day(o.getJSONArray("earlier")), p.keys().asSequence().associateWith { p.getInt(it) })
        } catch (_: JSONException) { Stats() }

        private fun Day.toJson() = JSONArray(listOf(day, talk.ms, talk.turns, talk.dbSum, talk.dbFrames, talk.loudest, talk.beeps, friendsMs, rooms, roomMs, musicMs, togetherMs, songs))
        private fun day(a: JSONArray) = Day(a.getLong(0), Talk(a.getLong(1), a.getInt(2), a.getLong(3), a.getLong(4), a.getInt(5), a.getInt(6)), a.getLong(7), a.getInt(8), a.getLong(9), a.getLong(10), a.getLong(11), a.getInt(12))
    }
}
