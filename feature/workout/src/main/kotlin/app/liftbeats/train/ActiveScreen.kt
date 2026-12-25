package app.liftbeats.train

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.workout.*
import kotlinx.coroutines.delay

/** Training itself: after each set, fill in what you did. */
@Composable
fun ActiveScreen(state: TrainState, actions: TrainActions, nav: TrainNav, modifier: Modifier = Modifier) {
    val log = state.log
    val w = log.active ?: return LaunchedEffect(Unit) { nav.back() }
    var open by rememberSaveable { mutableIntStateOf(w.entries.indexOfFirst { it.sets.size < it.plan.sets }.coerceAtLeast(0)) }
    var finishing by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf(false) }
    var news by rememberSaveable { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val buzz = LocalBuzz.current
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    LazyColumn(modifier.fillMaxSize().imePadding(), list, PaddingValues(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        item("title") {
            BackTitle(w.name, nav::back) { Menu("Workout options", listOf("Throw this workout away" to { discarding = true })) }
            Quiet("${minutes(now - w.id)}, ${count(w.sets, "set")} done. Every set is saved right away.")
        }
        val until = state.restUntil
        if (until != null && until > now) item("rest") { Rest(((until - now + 999) / 1000).coerceAtMost(state.restSec.toLong()), state.restSec, actions) }
        news?.let { item("news") { Panel { Row(verticalAlignment = Alignment.CenterVertically) { Icon(LiftIcons.Trophy, null, tint = MaterialTheme.colorScheme.primary); Text(it, Modifier.padding(start = Space.s), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) } } } }
        itemsIndexed(w.entries, { i, _ -> "entry$i" }) { i, entry ->
            val e = log.exercise(entry.exercise)
            Panel {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = if (open == i) "Close" else "Open") { open = if (open == i) -1 else i }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = MaterialTheme.typography.titleMedium)
                        Quiet("${entry.sets.size} of ${maxOf(entry.plan.sets, entry.sets.size)} sets")
                    }
                    if (entry.sets.size >= entry.plan.sets) Icon(LiftIcons.Check, "Finished", tint = MaterialTheme.colorScheme.primary)
                    Menu("Options for ${e.name}", listOf("Records and progress" to { nav.exercise(e.id) }, "Remove from this workout" to { actions.change { it.removeEntry(i) } }))
                }
                val before = log.lastTime(e.id)
                if (open == i && before.isNotEmpty()) Quiet("Last time: " + before.joinToString { log.show(it, e.kind) })
                entry.sets.forEachIndexed { k, s -> DoneSet(log, w, i, k, s, e, actions) }
                if (open == i) {
                    val suggested = log.suggest(i)
                    // Starts again from the suggestion after every set.
                    key(e.id, entry.sets.size) {
                        var kg by rememberSaveable { mutableDoubleStateOf(suggested.kg) }
                        var reps by rememberSaveable { mutableIntStateOf(suggested.reps) }
                        Text("Set ${entry.sets.size + 1}" + if (entry.sets.size < entry.plan.sets) " of ${entry.plan.sets}" else ", extra", style = MaterialTheme.typography.titleMedium)
                        SetFields(log, e, kg, reps, { kg = it }) { reps = it }
                        PrimaryButton("Save set", {
                            focus.clearFocus()
                            val set = SetDone(kg, reps, System.currentTimeMillis())
                            val next = log.addSet(i, set)
                            actions.change { it.addSet(i, set) }
                            val records = next.broken(next.active!!, i, entry.sets.size)
                            news = if (records.isEmpty()) null else "New record: " + records.joinToString(" and ") { it.label.lowercase() } + ", ${log.show(set, e.kind)}"
                            buzz(Buzz.DONE)
                            val last = entry.sets.size + 1 >= entry.plan.sets
                            if (entry.plan.restSec > 0) actions.rest(entry.plan.restSec)
                            if (last && entry.sets.size + 1 == entry.plan.sets) (w.entries.indices.firstOrNull { it > i && w.entries[it].sets.size < w.entries[it].plan.sets })?.let { open = it }
                        }, Modifier.fillMaxWidth(), LiftIcons.Check, enabled = reps > 0)
                    }
                }
            }
        }
        item("end") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                QuietButton("Add exercises", { nav.pick(null) }, Modifier.fillMaxWidth(), LiftIcons.Plus)
                val left = w.entries.any { it.sets.size < it.plan.sets }
                val finish = { val id = w.id; val keep = w.sets > 0; actions.skipRest(); actions.change { it.finish(System.currentTimeMillis()) }; nav.back(); if (keep) nav.workout(id) }
                if (left) QuietButton("Finish workout", { finishing = true }, Modifier.fillMaxWidth()) else PrimaryButton("Finish workout", finish, Modifier.fillMaxWidth(), LiftIcons.Check)
                if (finishing) Confirm("Finish now?", if (w.sets == 0) "You have not saved a set, so this workout will not be kept." else "Some sets are not done yet. What you did is saved.", "Finish", { finishing = false }, finish)
            }
        }
    }
    if (discarding) Confirm("Throw this workout away?", "The ${count(w.sets, "set")} you saved will be gone. This cannot be undone.", "Throw away", { discarding = false }) { actions.skipRest(); actions.change { it.discard() } }
}

@Composable
private fun SetFields(log: Log, e: Exercise, kg: Double, reps: Int, onKg: (Double) -> Unit, onReps: (Int) -> Unit) {
    if (e.kind != Kind.TIME) {
        NumberBox((if (e.kind == Kind.BODY) "Extra weight" else "Weight") + ", ${log.unit.label}", kg / log.unit.kg, log.unit.step, { onKg(it * log.unit.kg) })
        e.note?.let { Quiet(it) }
    }
    NumberBox(if (e.kind == Kind.TIME) "Seconds" else "Reps", reps.toDouble(), if (e.kind == Kind.TIME) 5.0 else 1.0, { onReps(it.toInt()) }, decimals = false)
}

@Composable
private fun DoneSet(log: Log, w: Workout, entry: Int, k: Int, s: SetDone, e: Exercise, actions: TrainActions) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Change set ${k + 1}") { editing = true }.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Quiet("${k + 1}", Modifier.width(28.dp))
        Text(log.show(s, e.kind), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (log.broken(w, entry, k).isNotEmpty()) Icon(LiftIcons.Trophy, "Record", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
    if (editing) {
        var kg by remember { mutableDoubleStateOf(s.kg) }
        var reps by remember { mutableIntStateOf(s.reps) }
        AlertDialog(
            { editing = false }, { TextButton({ editing = false; actions.change { it.changeSet(entry, k, SetDone(kg, reps)) } }, enabled = reps > 0) { Text("Save") } },
            dismissButton = { TextButton({ editing = false; actions.change { it.removeSet(entry, k) } }) { Text("Delete set") } },
            title = { Text("${e.name}, set ${k + 1}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(Space.s)) { SetFields(log, e, kg, reps, { kg = it }) { reps = it } } },
        )
    }
}

@Composable
private fun Rest(left: Long, total: Int, actions: TrainActions) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Quiet("Rest"); Text(mmss(left), style = MaterialTheme.typography.headlineMedium) }
        QuietButton("+30 s", { actions.rest(left.toInt() + 30) }); Spacer(Modifier.width(Space.s)); QuietButton("Skip", actions::skipRest)
    }
    LinearProgressIndicator({ (left.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.outlineVariant)
}

/** Shown above the tabs on every other page, so that the workout is one tap away. */
@Composable
fun WorkoutStrip(state: TrainState, onOpen: () -> Unit) {
    val w = state.log.active ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.restUntil) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val rest = state.restUntil?.minus(now)?.takeIf { it > 0 }
    StyledSurface(Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClickLabel = "Open workout", onClick = onOpen).padding(horizontal = Space.m, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Icon(LiftIcons.Dumbbell, null, Modifier.size(20.dp))
            Text(w.name, Modifier.weight(1f).padding(horizontal = Space.s), maxLines = 1, style = MaterialTheme.typography.titleMedium)
            Text(if (rest != null) "Rest ${mmss((rest + 999) / 1000)}" else count(w.sets, "set"), color = if (rest != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
