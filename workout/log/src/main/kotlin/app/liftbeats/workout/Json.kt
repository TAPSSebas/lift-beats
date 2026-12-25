package app.liftbeats.workout

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The saved form of a [Log]. */
object LogFile {
    private const val VERSION = 1

    fun write(l: Log): String = JSONObject()
        .put("version", VERSION).put("unit", l.unit.name).put("sharing", l.sharing)
        .put("plans", array(l.plans) { p -> JSONObject().put("id", p.id).put("name", p.name).put("items", array(p.items, ::item)) })
        .put("own", array(l.own) { e -> JSONObject().put("id", e.id).put("name", e.name).put("muscle", e.muscle.name).put("kind", e.kind.name) })
        .put("history", array(l.history, ::workout))
        .apply { l.active?.let { put("active", workout(it)) } }
        .toString()

    /** @throws JSONException if this is not a saved log, so that the caller never replaces it by an empty one. */
    fun read(text: String): Log {
        val o = JSONObject(text)
        if (o.getInt("version") > VERSION) throw JSONException("Made by a newer version")
        return Log(
            plans = o.getJSONArray("plans").map { p -> Plan(p.getLong("id"), p.getString("name"), p.getJSONArray("items").map(::item)) },
            history = o.getJSONArray("history").map(::workout),
            active = o.optJSONObject("active")?.let(::workout),
            own = o.getJSONArray("own").map { e ->
                Exercise(e.getString("id"), e.getString("name"), Muscle.entries.firstOrNull { it.name == e.getString("muscle") } ?: Muscle.OTHER, Kind.entries.firstOrNull { it.name == e.getString("kind") } ?: Kind.WEIGHT)
            },
            unit = WeightUnit.entries.firstOrNull { it.name == o.optString("unit") } ?: WeightUnit.KG,
            sharing = o.optBoolean("sharing", false),
        )
    }

    private fun item(i: PlanItem) = JSONObject().put("exercise", i.exercise).put("sets", i.sets).put("reps", i.reps).put("rest", i.restSec)
    private fun item(o: JSONObject) = PlanItem(o.getString("exercise"), o.getInt("sets"), o.getInt("reps"), o.getInt("rest"))

    private fun workout(w: Workout) = JSONObject().put("id", w.id).put("name", w.name)
        .apply { w.end?.let { put("end", it) }; w.planId?.let { put("plan", it) } }
        .put("entries", array(w.entries) { e -> JSONObject().put("plan", item(e.plan)).put("exercise", e.exercise).put("sets", array(e.sets) { s -> JSONObject().put("kg", s.kg).put("reps", s.reps).put("at", s.at) }) })

    private fun workout(o: JSONObject) = Workout(
        o.getLong("id"), o.getString("name"),
        o.getJSONArray("entries").map { e -> Entry(e.getString("exercise"), e.getJSONArray("sets").map { s -> SetDone(s.getDouble("kg"), s.getInt("reps"), s.optLong("at")) }, item(e.getJSONObject("plan"))) },
        if (o.has("end")) o.getLong("end") else null, if (o.has("plan")) o.getLong("plan") else null,
    )

    private fun <T> array(all: List<T>, how: (T) -> JSONObject) = JSONArray().also { a -> all.forEach { a.put(how(it)) } }
    private fun <T> JSONArray.map(how: (JSONObject) -> T) = List(length()) { how(getJSONObject(it)) }
}
