package app.liftbeats.train

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.workout.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Weeks start on Monday. */
fun weekStart(): Long = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun planDetail(p: Plan, log: Log) = if (p.items.isEmpty()) "No exercises yet" else p.items.joinToString { log.exercise(it.exercise).name }

@Composable
fun TrainScreen(state: TrainState, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    state.opened?.let { o ->
        AlertDialog(
            { actions.useOpened(false) }, { TextButton({ actions.useOpened(true) }) { Text("Replace") } }, dismissButton = { TextButton({ actions.useOpened(false) }) { Text("Cancel") } },
            title = { Text("Replace your training?") },
            text = { Text("The copy has ${count(o.plans.size, "workout plan")} and ${count(o.history.size, "finished workout")}. It replaces the ${count(log.plans.size, "plan")} and ${count(log.history.size, "finished workout")} on this phone. This cannot be undone.") },
        )
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item { ScreenTitle("Train") }
        if (state.problem != null) item { Text(state.problem, color = MaterialTheme.colorScheme.error) }
        val a = log.active
        if (a != null) item {
            Panel {
                Text(a.name, style = MaterialTheme.typography.titleLarge)
                Quiet("Started ${minutes(System.currentTimeMillis() - a.id)} ago, ${count(a.sets, "set")} done")
                PrimaryButton("Continue workout", nav::active, Modifier.fillMaxWidth(), LiftIcons.Play)
            }
        }
        item { SectionTitle("My workouts") }
        items(log.plans, key = { it.id }) { p -> StyledSurface(Modifier.fillMaxWidth()) { Box(Modifier.padding(horizontal = Space.m)) { MediaRow(p.name, planDetail(p, log), { nav.plan(p.id) }, icon = LiftIcons.Dumbbell) { Arrow() } } } }
        if (log.plans.isEmpty()) item {
            Panel {
                Quiet("Make a workout once, then start it every time you train. Or begin with an example and change it.")
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Exercises.examples.forEach { (name, items) ->
                        QuietButton(name, { val id = System.currentTimeMillis(); actions.change { it.savePlan(Plan(id, name, items)) }; nav.plan(id) }, Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                val create = { val id = System.currentTimeMillis(); actions.change { it.savePlan(Plan(id, "New workout")) }; nav.plan(id) }
                if (log.plans.isEmpty()) PrimaryButton("New workout", create, Modifier.fillMaxWidth(), LiftIcons.Plus) else QuietButton("New workout", create, Modifier.fillMaxWidth(), LiftIcons.Plus)
                if (a == null) QuietButton("Start without a plan", { actions.change { it.start(null, System.currentTimeMillis()) }; nav.active() }, Modifier.fillMaxWidth(), LiftIcons.Play)
            }
        }
        item { SectionTitle("This week") }
        item {
            val week = log.history.filter { it.id >= weekStart() }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Tile("Workouts", "${week.size}", Modifier.weight(1f)); Tile("Sets", "${week.sumOf { it.sets }}", Modifier.weight(1f)); Tile("Records", "${week.sumOf { log.recordCount(it) }}", Modifier.weight(1f))
            }
        }
        item {
            Panel {
                MediaRow("Records", "Your best lifts and progress", nav::records, icon = LiftIcons.Trophy) { Arrow() }
                MediaRow("History", if (log.history.isEmpty()) "No workouts yet" else count(log.history.size, "workout"), nav::history, icon = LiftIcons.Again) { Arrow() }
                MediaRow("Leaderboard", if (log.sharing) "You are sharing with friends in your room" else "Off, nobody sees your numbers", nav::board, icon = LiftIcons.Stats) { Arrow() }
            }
        }
        item {
            Panel {
                Text("Weights in", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { WeightUnit.entries.forEach { u -> FilterChip(log.unit == u, { actions.change { it.copy(unit = u) } }, { Text(if (u == WeightUnit.KG) "Kilograms" else "Pounds") }) } }
                Quiet("Workouts are saved on this phone after every set, without internet. Keep a copy somewhere else now and then.")
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) { QuietButton("Save a copy", actions::export, Modifier.weight(1f)); QuietButton("Open a copy", actions::import, Modifier.weight(1f)) }
            }
        }
    }
}

/** Making and changing a workout. Everything is saved while typing. */
@Composable
fun PlanScreen(state: TrainState, id: Long, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    val plan = log.plan(id) ?: return LaunchedEffect(Unit) { nav.back() }
    var deleting by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(plan.name) }
    fun save(how: (Plan) -> Plan) = actions.change { l -> l.plan(id)?.let { l.savePlan(how(it)) } ?: l }
    fun item(i: Int, how: (PlanItem) -> PlanItem) = save { p -> p.copy(items = p.items.mapIndexed { k, x -> if (k == i) how(x) else x }) }
    fun move(i: Int, by: Int) = save { p -> p.copy(items = p.items.toMutableList().apply { add((i + by).coerceIn(0, size - 1), removeAt(i)) }) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item { BackTitle("Workout", nav::back) { Menu("Workout options", listOf("Delete workout" to { deleting = true })) } }
        item { OutlinedTextField(name, { t -> name = t.take(Log.MAX_NAME); save { it.copy(name = name.trim().ifEmpty { "Workout" }) } }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) }
        item {
            if (log.active != null) QuietButton("Another workout is going on", nav::active, Modifier.fillMaxWidth())
            else PrimaryButton("Start workout", { actions.change { l -> l.start(l.plan(id), System.currentTimeMillis()) }; nav.active() }, Modifier.fillMaxWidth(), LiftIcons.Play, enabled = plan.items.isNotEmpty())
        }
        itemsIndexed(plan.items) { i, x ->
            val e = log.exercise(x.exercise)
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(e.name, style = MaterialTheme.typography.titleMedium); Quiet(e.muscle.label) }
                    Menu("Options for ${e.name}", listOfNotNull(
                        ("Move up" to { move(i, -1) }).takeIf { i > 0 }, ("Move down" to { move(i, 1) }).takeIf { i < plan.items.lastIndex },
                        "Records and progress" to { nav.exercise(e.id) }, "Remove" to { save { p -> p.copy(items = p.items.filterIndexed { k, _ -> k != i }) } },
                    ))
                }
                Counter("Sets", "${x.sets}", { item(i) { it.copy(sets = (it.sets - 1).coerceAtLeast(1)) } }) { item(i) { it.copy(sets = (it.sets + 1).coerceAtMost(20)) } }
                val step = if (e.kind == Kind.TIME) 5 else 1
                Counter(if (e.kind == Kind.TIME) "Seconds" else "Reps", "${x.reps}", { item(i) { it.copy(reps = (it.reps - step).coerceAtLeast(step)) } }) { item(i) { it.copy(reps = (it.reps + step).coerceAtMost(600)) } }
                Counter("Rest", if (x.restSec == 0) "Off" else mmss(x.restSec.toLong()), { item(i) { it.copy(restSec = (it.restSec - 15).coerceAtLeast(0)) } }) { item(i) { it.copy(restSec = (it.restSec + 15).coerceAtMost(600)) } }
            }
        }
        item { QuietButton("Add exercises", { nav.pick(id) }, Modifier.fillMaxWidth(), LiftIcons.Plus) }
    }
    if (deleting) Confirm("Delete ${plan.name}?", "Finished workouts and records stay.", "Delete", { deleting = false }) { actions.change { it.deletePlan(id) } }
}

@Composable
private fun Counter(title: String, shown: String, onLess: () -> Unit, onMore: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f))
    IconButton(onLess) { Icon(LiftIcons.Minus, "Fewer: $title") }
    Text(shown, Modifier.widthIn(min = 48.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    IconButton(onMore) { Icon(LiftIcons.Plus, "More: $title") }
}

@Composable
fun PickScreen(state: TrainState, planId: Long?, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    var query by rememberSaveable { mutableStateOf("") }
    var muscle by rememberSaveable { mutableStateOf<Muscle?>(null) }
    var making by remember { mutableStateOf(false) }
    val chosen = if (planId != null) log.plan(planId)?.items.orEmpty().map { it.exercise } else log.active?.entries.orEmpty().map { it.exercise }
    fun add(e: Exercise) = actions.change { l ->
        if (planId == null) l.addEntry(e.id)
        else l.plan(planId)?.let { p -> l.savePlan(p.copy(items = p.items + PlanItem(e.id, reps = if (e.kind == Kind.TIME) 30 else 10))) } ?: l
    }
    val done = buzzing(Buzz.DONE) {}
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item { BackTitle("Add exercises", nav::back) { TextButton(nav::back) { Text("Done") } } }
        item { OutlinedTextField(query, { query = it.take(Log.MAX_NAME) }, Modifier.fillMaxWidth(), placeholder = { Text("Search") }, singleLine = true, shape = LocalAppStyle.current.buttonShape, leadingIcon = { Icon(LiftIcons.Search, null) }) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = Space.s), Arrangement.spacedBy(Space.s)) {
                FilterChip(muscle == null, { muscle = null }, { Text("All") }); Muscle.entries.forEach { m -> FilterChip(muscle == m, { muscle = m }, { Text(m.label) }) }
            }
        }
        items(log.search(query, muscle), key = { it.id }) { e ->
            val n = chosen.count { it == e.id }
            MediaRow(e.name, listOfNotNull(e.muscle.label, if (n > 0) "added" + if (n > 1) " $n times" else "" else null).joinToString(", "), { add(e); done() }) {
                Icon(if (n > 0) LiftIcons.Check else LiftIcons.Plus, null, tint = if (n > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { QuietButton(if (query.isBlank()) "Make your own exercise" else "Make \"${query.trim()}\"", { making = true }, Modifier.fillMaxWidth().padding(top = Space.m), LiftIcons.Plus) }
    }
    if (making) MakeExercise(query.trim(), muscle ?: Muscle.OTHER, { making = false }) { name, m, kind ->
        actions.change { l ->
            val (next, e) = l.addExercise(name, m, kind, System.currentTimeMillis())
            if (planId == null) next.addEntry(e.id) else next.plan(planId)?.let { p -> next.savePlan(p.copy(items = p.items + PlanItem(e.id, reps = if (kind == Kind.TIME) 30 else 10))) } ?: next
        }
        query = ""
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MakeExercise(start: String, first: Muscle, onClose: () -> Unit, onDone: (String, Muscle, Kind) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    var muscle by rememberSaveable { mutableStateOf(first) }
    var kind by rememberSaveable { mutableStateOf(Kind.WEIGHT) }
    AlertDialog(
        onClose, { TextButton({ onClose(); onDone(name, muscle, kind) }, enabled = name.isNotBlank()) { Text("Add") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
        title = { Text("Your own exercise") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                OutlinedTextField(name, { name = it.take(Log.MAX_NAME) }, label = { Text("Name") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) { Muscle.entries.forEach { m -> FilterChip(muscle == m, { muscle = m }, { Text(m.label) }) } }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) { Kind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(when (k) { Kind.WEIGHT -> "Weight"; Kind.BODY -> "Bodyweight"; Kind.TIME -> "Time" }) }) } }
            }
        },
    )
}
