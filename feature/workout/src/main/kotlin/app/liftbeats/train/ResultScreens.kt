package app.liftbeats.train

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.workout.*
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(state: TrainState, nav: TrainNav, modifier: Modifier = Modifier) = LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
    item { BackTitle("History", nav::back) }
    val all = state.log.history.sortedByDescending { it.id }
    if (all.isEmpty()) item { Quiet("Finished workouts appear here.") }
    items(all, key = { it.id }) { w -> MediaRow(w.name, "${day(w.id)}, ${count(w.sets, "set")}", { nav.workout(w.id) }, icon = LiftIcons.Dumbbell) { if (state.log.recordCount(w) > 0) Icon(LiftIcons.Trophy, "Has records", tint = MaterialTheme.colorScheme.primary); Arrow() } }
}

@Composable
fun WorkoutScreen(state: TrainState, id: Long, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    val w = log.workout(id) ?: return LaunchedEffect(Unit) { nav.back() }
    var deleting by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item { BackTitle(w.name, nav::back) { Menu("Workout options", listOf("Delete from history" to { deleting = true })) }; Quiet(day(w.id)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Tile("Time", minutes((w.end ?: w.id) - w.id), Modifier.weight(1f)); Tile("Sets", "${w.sets}", Modifier.weight(1f)); Tile("Records", "${log.recordCount(w)}", Modifier.weight(1f))
            }
        }
        item { Panel { InfoRow("Total weight moved", log.total(log.volume(w))) } }
        items(w.entries.indices.toList()) { i ->
            val entry = w.entries[i]; val e = log.exercise(entry.exercise)
            Panel {
                MediaRow(e.name, e.muscle.label, { nav.exercise(e.id) }) { Arrow() }
                entry.sets.forEachIndexed { k, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Quiet("${k + 1}", Modifier.width(28.dp)); Text(log.show(s, e.kind), Modifier.weight(1f))
                        val broken = log.broken(w, i, k)
                        if (broken.isNotEmpty()) { Icon(LiftIcons.Trophy, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary); Text(broken.joinToString { it.label }, Modifier.padding(start = Space.xs), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
    if (deleting) Confirm("Delete this workout?", "Its sets and records will be gone. This cannot be undone.", "Delete", { deleting = false }) { actions.change { it.deleteWorkout(id) } }
}

@Composable
fun RecordsScreen(state: TrainState, nav: TrainNav, modifier: Modifier = Modifier) = LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
    val log = state.log
    item { BackTitle("Records", nav::back) }
    val done = log.history.flatMap { w -> w.entries.map { it.exercise } }.distinct().map(log::exercise)
    if (done.isEmpty()) item { Quiet("Your best lifts appear here after your first workout.") }
    Muscle.entries.forEach { m ->
        val some = done.filter { it.muscle == m }.sortedBy { it.name }
        if (some.isNotEmpty()) {
            item { SectionTitle(m.label) }
            items(some, key = { it.id }) { e ->
                val best = log.records(e.id).let { it[Record.WEIGHT].takeIf { _ -> e.kind == Kind.WEIGHT } ?: it[Record.REPS] ?: it[Record.TIME] }
                MediaRow(e.name, best?.let { "${log.show(it.set, e.kind)}, ${shortDay(it.workout)}" } ?: "Nothing to compare yet", { nav.exercise(e.id) }) { Arrow() }
            }
        }
    }
}

@Composable
fun ExerciseScreen(state: TrainState, id: String, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    val e = log.exercise(id)
    val records = log.records(id)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item { BackTitle(e.name, nav::back); Quiet(listOfNotNull(e.muscle.label, e.note).joinToString(". ")) }
        if (records.isEmpty()) item { Quiet("Do this exercise once, and your records and progress appear here.") }
        else item {
            Panel {
                records.forEach { (r, b) ->
                    InfoRow(r.label, when (r) { Record.WEIGHT, Record.ONE_REP -> log.show((b.value * 10).roundToInt() / 10.0); Record.REPS -> "${b.value.toInt()}"; Record.TIME -> "${b.value.toInt()} s" })
                    Quiet("${log.show(b.set, e.kind)}, ${shortDay(b.workout)}")
                }
            }
        }
        val points = log.progress(id)
        if (points.size > 1) item { SectionTitle(when (e.kind) { Kind.WEIGHT -> "Estimated one-rep max"; Kind.BODY -> "Most reps"; Kind.TIME -> "Longest time" }); Panel { Progress(log, e, points.takeLast(20)) } }
        if (records.containsKey(Record.ONE_REP)) item { Quiet("The one-rep max is worked out from sets of up to 12 reps. It is an estimate, not something to try without a spotter.") }
        val times = log.history.filter { w -> w.entries.any { it.exercise == id } }.sortedByDescending { it.id }
        if (times.isNotEmpty()) item {
            SectionTitle("Every time")
            Panel { times.take(30).forEach { w -> MediaRow(shortDay(w.id), w.entries.filter { it.exercise == id }.flatMap { it.sets }.joinToString { log.show(it, e.kind) }, { nav.workout(w.id) }) { Arrow() } } }
        }
    }
}

/** One line, one dot per workout. Tap near a dot for its number. */
@Composable
private fun Progress(log: Log, e: Exercise, points: List<Pair<Long, Double>>) {
    var picked by rememberSaveable(points.size) { mutableIntStateOf(points.lastIndex) }
    val (at, value) = points[picked.coerceIn(points.indices)]
    fun say(v: Double) = when (e.kind) { Kind.WEIGHT -> log.show((v * 10).roundToInt() / 10.0); Kind.BODY -> "${v.toInt()}"; Kind.TIME -> "${v.toInt()} s" }
    val scheme = MaterialTheme.colorScheme
    val low = points.minOf { it.second }; val high = points.maxOf { it.second }
    InfoRow(shortDay(at), say(value))
    Canvas(
        Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = points.joinToString { "${shortDay(it.first)} ${say(it.second)}" } }
            .pointerInput(points.size) { detectTapGestures { picked = ((it.x - 8.dp.toPx()) / (size.width - 16.dp.toPx()) * points.lastIndex).roundToInt().coerceIn(points.indices) } },
    ) {
        val edge = 8.dp.toPx(); val span = (high - low).coerceAtLeast(high * 0.05).coerceAtLeast(0.1)
        fun place(i: Int) = Offset(edge + (size.width - 2 * edge) * i / points.lastIndex, (size.height - edge - (size.height - 2 * edge) * ((points[i].second - low) / span)).toFloat())
        drawLine(scheme.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        drawPath(Path().apply { points.indices.forEach { i -> place(i).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }, scheme.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.indices.forEach { i -> drawCircle(scheme.surface, 6.dp.toPx(), place(i)); drawCircle(scheme.primary, if (i == picked) 6.dp.toPx() else 4.dp.toPx(), place(i)) }
    }
    Row { Quiet(shortDay(points.first().first), Modifier.weight(1f)); Quiet(shortDay(points.last().first)) }
    Quiet("From ${say(low)} to ${say(high)}")
}

@Composable
fun BoardScreen(state: TrainState, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    var by by rememberSaveable { mutableStateOf(Ranking.WEEK) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item { BackTitle("Leaderboard", nav::back) }
        // Gone once it is on. After that it is only in Settings, so that this page shows just the list.
        if (!log.sharing) item {
            Panel {
                SwitchRow("Share my numbers", false, { on -> actions.change { it.copy(sharing = on) } }, detail = "Off until you turn it on. You can turn it off again in Settings.")
                Quiet("Friends in your room see your name, this week's workouts and total weight, and your estimated maxes for bench, squat and deadlift. It goes from phone to phone, without internet, and is never saved on theirs.")
            }
        }
        if (!state.inRoom) { item { Quiet("Open or join a room in Connect. Friends who share then appear here.") }; return@LazyColumn }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(Space.s)) { Ranking.entries.forEach { r -> FilterChip(by == r, { by = r }, { Text(r.label) }) } } }
        val all = (state.board.map { it to false } + (state.me to true).let { if (log.sharing) listOf(it) else emptyList() }).sortedByDescending { by.value(it.first) }
        if (all.none { !it.second }) item { Quiet("Nobody else in this room is sharing yet. Everyone needs Lift Beats Pro.") }
        items(all.size) { i ->
            val (s, me) = all[i]
            // Equal numbers share a place.
            val place = 1 + all.count { by.value(it.first) > by.value(s) }
            StyledSurface(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(Space.m).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Text("$place", Modifier.width(36.dp), style = MaterialTheme.typography.headlineSmall, color = if (place == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) { Text(if (me) "${s.name} (you)" else s.name, style = MaterialTheme.typography.titleMedium); Quiet("${count(s.workouts, "workout")} this week") }
                    Text(if (by.value(s) == 0) "None yet" else log.total(by.value(s).toDouble()), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
