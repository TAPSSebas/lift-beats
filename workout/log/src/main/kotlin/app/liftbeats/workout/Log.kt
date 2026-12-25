package app.liftbeats.workout

import java.util.Locale
import kotlin.math.roundToInt

/** One exercise in a workout that the user made. For timed exercises, [reps] is a number of seconds. */
data class PlanItem(val exercise: String, val sets: Int = 3, val reps: Int = 10, val restSec: Int = 90)

data class Plan(val id: Long, val name: String, val items: List<PlanItem> = emptyList())

/** One finished set. Always kilograms, whatever is shown. For timed exercises, [reps] is a number of seconds. */
data class SetDone(val kg: Double, val reps: Int, val at: Long = 0)

/** [plan] is what was intended, if anything. */
data class Entry(val exercise: String, val sets: List<SetDone> = emptyList(), val plan: PlanItem = PlanItem(exercise))

/** [id] is the moment it started. [end] is null while it is going on. */
data class Workout(val id: Long, val name: String, val entries: List<Entry> = emptyList(), val end: Long? = null, val planId: Long? = null) {
    val sets get() = entries.sumOf { it.sets.size }
}

enum class WeightUnit(val label: String, val kg: Double, val step: Double) { KG("kg", 1.0, 2.5), LB("lb", 0.45359237, 5.0) }

/** What can be beaten. */
enum class Record(val label: String) { WEIGHT("Heaviest weight"), ONE_REP("Estimated one-rep max"), REPS("Most reps"), TIME("Longest time") }

data class Best(val value: Double, val set: SetDone, val workout: Long)

/** Everything about training. Never changed in place, so that a half-made change can never be saved. */
data class Log(
    val plans: List<Plan> = emptyList(),
    val history: List<Workout> = emptyList(),
    /** The workout that is going on now. */
    val active: Workout? = null,
    val own: List<Exercise> = emptyList(),
    val unit: WeightUnit = WeightUnit.KG,
    /** Whether friends in a room may see [Score]. Off until the user turns it on. */
    val sharing: Boolean = false,
) {
    private val byId by lazy { (Exercises.all + own).associateBy { it.id } }

    fun exercise(id: String) = byId[id] ?: Exercise(id, "Unknown exercise", Muscle.OTHER)
    fun workout(id: Long) = history.firstOrNull { it.id == id }
    fun plan(id: Long) = plans.firstOrNull { it.id == id }

    fun search(text: String, muscle: Muscle?): List<Exercise> {
        val words = text.lowercase().split(' ', '-').filter { it.isNotEmpty() }
        return (own + Exercises.all).filter { e -> (muscle == null || e.muscle == muscle) && words.all { it in e.name.lowercase().replace('-', ' ') || it in e.muscle.label.lowercase() } }
    }

    // --- Making workouts ---

    fun savePlan(p: Plan) = copy(plans = if (plan(p.id) == null) plans + p else plans.map { if (it.id == p.id) p else it })
    fun deletePlan(id: Long) = copy(plans = plans.filterNot { it.id == id })

    fun addExercise(name: String, muscle: Muscle, kind: Kind, now: Long): Pair<Log, Exercise> {
        val e = Exercise("own-$now", name.trim().take(MAX_NAME), muscle, kind)
        return copy(own = own + e) to e
    }

    // --- Training ---

    fun start(plan: Plan?, now: Long) =
        if (active != null) this else copy(active = Workout(now, plan?.name ?: "Workout", plan?.items.orEmpty().map { Entry(it.exercise, plan = it) }, planId = plan?.id))

    private fun change(entry: Int, how: (Entry) -> Entry): Log {
        val a = active ?: return this
        return copy(active = a.copy(entries = a.entries.mapIndexed { i, e -> if (i == entry) how(e) else e }))
    }

    fun addSet(entry: Int, set: SetDone) = change(entry) { it.copy(sets = it.sets + set) }
    fun changeSet(entry: Int, at: Int, set: SetDone) = change(entry) { e -> e.copy(sets = e.sets.mapIndexed { i, s -> if (i == at) set.copy(at = s.at) else s }) }
    fun removeSet(entry: Int, at: Int) = change(entry) { e -> e.copy(sets = e.sets.filterIndexed { i, _ -> i != at }) }
    fun addEntry(exercise: String) = active?.let { copy(active = it.copy(entries = it.entries + Entry(exercise))) } ?: this
    fun removeEntry(entry: Int) = active?.let { copy(active = it.copy(entries = it.entries.filterIndexed { i, _ -> i != entry })) } ?: this

    /** Exercises without a set are left out. A workout without any set is not kept. */
    fun finish(now: Long): Log {
        val a = active ?: return this
        val done = a.copy(entries = a.entries.filter { it.sets.isNotEmpty() }, end = now)
        return copy(active = null, history = if (done.entries.isEmpty()) history else history + done)
    }
    fun discard() = copy(active = null)
    fun deleteWorkout(id: Long) = copy(history = history.filterNot { it.id == id })

    /** The sets of the last finished workout with this exercise. */
    fun lastTime(exercise: String): List<SetDone> =
        history.sortedByDescending { it.id }.firstNotNullOfOrNull { w -> w.entries.filter { it.exercise == exercise }.flatMap { it.sets }.ifEmpty { null } }.orEmpty()

    /** What to fill in for the next set: like the last one now, else the same set of last time, else the plan. */
    fun suggest(entry: Int): SetDone {
        val e = active?.entries?.getOrNull(entry) ?: return SetDone(0.0, 10)
        val before = lastTime(e.exercise)
        return e.sets.lastOrNull() ?: before.getOrNull(e.sets.size) ?: before.lastOrNull() ?: SetDone(0.0, e.plan.reps)
    }

    // --- Records ---

    private fun measures(kind: Kind) = when (kind) {
        Kind.WEIGHT -> listOf(Record.WEIGHT, Record.ONE_REP)
        Kind.BODY -> listOf(Record.REPS, Record.WEIGHT)
        Kind.TIME -> listOf(Record.TIME)
    }

    private fun measure(r: Record, s: SetDone) = when (r) {
        Record.WEIGHT -> s.kg
        Record.ONE_REP -> oneRepMax(s) ?: 0.0
        Record.REPS, Record.TIME -> s.reps.toDouble()
    }

    /** The best set ever for each thing that counts for this exercise. */
    fun records(exercise: String): Map<Record, Best> {
        val all = history.flatMap { w -> w.entries.filter { it.exercise == exercise }.flatMap { e -> e.sets.map { it to w.id } } }
        return measures(exercise(exercise).kind).mapNotNull { r ->
            // The first one counts: equalling a record does not move its date.
            all.maxByOrNull { (s, _) -> measure(r, s) }?.takeIf { measure(r, it.first) > 0 }?.let { (s, w) -> r to Best(measure(r, s), s, w) }
        }.toMap()
    }

    /**
     * Records that one set of [workout] broke, compared with everything before it. The very first
     * workout with an exercise breaks nothing, because there is nothing to beat yet.
     */
    fun broken(workout: Workout, entry: Int, set: Int): List<Record> {
        val e = workout.entries.getOrNull(entry) ?: return emptyList()
        val s = e.sets.getOrNull(set) ?: return emptyList()
        val earlier = history.filter { it.id < workout.id }.flatMap { w -> w.entries.filter { it.exercise == e.exercise }.flatMap { it.sets } }
        if (earlier.isEmpty()) return emptyList()
        val today = workout.entries.take(entry).filter { it.exercise == e.exercise }.flatMap { it.sets } + e.sets.take(set)
        return measures(exercise(e.exercise).kind).filter { r -> measure(r, s) > 0 && (earlier + today).all { measure(r, it) < measure(r, s) - 0.01 } }
    }

    fun recordCount(w: Workout) = w.entries.indices.sumOf { i -> w.entries[i].sets.indices.count { broken(w, i, it).isNotEmpty() } }

    /** Total weight moved. Exercises without weight add nothing. */
    fun volume(w: Workout) = w.entries.filter { exercise(it.exercise).kind != Kind.TIME }.sumOf { e -> e.sets.sumOf { it.kg * it.reps } }

    /** The best value of each workout with this exercise, oldest first, for a chart. */
    fun progress(exercise: String): List<Pair<Long, Double>> {
        val r = when (exercise(exercise).kind) { Kind.WEIGHT -> Record.ONE_REP; Kind.BODY -> Record.REPS; Kind.TIME -> Record.TIME }
        return history.sortedBy { it.id }.mapNotNull { w -> w.entries.filter { it.exercise == exercise }.flatMap { it.sets }.maxOfOrNull { measure(r, it) }?.takeIf { it > 0 }?.let { w.id to it } }
    }

    /** What friends see if the user shares. [weekStart] is the first moment of this week. */
    fun score(name: String, weekStart: Long): Score {
        val week = history.filter { it.id >= weekStart }
        fun best(id: String) = records(id)[Record.ONE_REP]?.value?.roundToInt() ?: 0
        return Score(name, week.size, week.sumOf { volume(it) }.roundToInt(), best("bench"), best("squat"), best("deadlift"))
    }

    fun show(kg: Double) = "${number(kg / unit.kg)} ${unit.label}"

    fun show(s: SetDone, kind: Kind) = when (kind) {
        Kind.WEIGHT -> "${show(s.kg)} × ${s.reps}"
        Kind.BODY -> if (s.kg > 0) "${s.reps} reps +${show(s.kg)}" else "${s.reps} reps"
        Kind.TIME -> "${s.reps} s"
    }

    companion object {
        const val MAX_NAME = 40

        /** Epley's formula. Above twelve repetitions it says too little about strength. */
        fun oneRepMax(s: SetDone): Double? = when {
            s.kg <= 0 || s.reps !in 1..12 -> null
            s.reps == 1 -> s.kg
            else -> s.kg * (1 + s.reps / 30.0)
        }

        /** At most two decimals, and none that are zero. */
        fun number(v: Double): String = String.format(Locale.US, "%.2f", v).let { t ->
            // Pounds are saved as kilograms, so 135 can come back as 134.999.
            val near = (v * 10).roundToInt() / 10.0
            if (kotlin.math.abs(v - near) < 0.02) String.format(Locale.US, "%.1f", near).removeSuffix(".0") else t.trimEnd('0').removeSuffix(".")
        }

        /** Accepts a comma too. Null when it is not a number that makes sense. */
        fun read(text: String): Double? = text.trim().replace(',', '.').ifEmpty { "0" }.toDoubleOrNull()?.takeIf { it in 0.0..2000.0 }
    }
}
