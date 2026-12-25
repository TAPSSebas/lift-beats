package app.liftbeats.train

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.workout.Log
import app.liftbeats.workout.Score
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TrainState(
    val log: Log = Log(),
    /** When the rest is over, on the clock of [System.currentTimeMillis]. Null while not resting. */
    val restUntil: Long? = null,
    val restSec: Int = 0,
    val inRoom: Boolean = false,
    /** Friends in the room who share. */
    val board: List<Score> = emptyList(),
    val me: Score = Score("Me", 0, 0, 0, 0, 0),
    /** A copy that was opened, waiting for the user to agree. */
    val opened: Log? = null,
    /** Why saving fails, if it does. */
    val problem: String? = null,
)

interface TrainActions {
    /** Every change goes through here and is saved at once. */
    fun change(how: (Log) -> Log)
    fun rest(seconds: Int)
    fun skipRest()
    fun export()
    fun import()
    fun useOpened(yes: Boolean)
}

/** Where a screen can lead. */
interface TrainNav {
    fun plan(id: Long)
    fun active()
    fun history()
    fun workout(id: Long)
    fun records()
    fun exercise(id: String)
    fun board()
    /** [plan] is null to add to the workout that is going on. */
    fun pick(plan: Long?)
    fun back()
}

private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val SHORT_DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
internal fun day(ms: Long): String = DAY.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
internal fun shortDay(ms: Long): String = SHORT_DAY.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
internal fun minutes(ms: Long) = (ms / 60_000).let { if (it < 60) "$it min" else "${it / 60} h ${it % 60} min" }
internal fun count(n: Int, one: String, many: String = one + "s") = if (n == 1) "1 $one" else "$n $many"
internal fun mmss(sec: Long) = "%d:%02d".format(sec / 60, sec % 60)

/** Weight in thousands stays short. */
internal fun Log.total(kg: Double) = String.format(Locale.US, "%,d", Math.round(kg / unit.kg)) + " " + unit.label

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun BackTitle(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) = Column {
    IconButton(onBack, Modifier.offset(x = (-12).dp)) { Icon(LiftIcons.Back, "Back") }
    ScreenTitle(title, trailing = trailing)
}

@Composable
internal fun Tile(title: String, value: String, modifier: Modifier) = StyledSurface(modifier) {
    Column(Modifier.fillMaxWidth().padding(Space.m).semantics(mergeDescendants = true) {}) {
        Quiet(title)
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
    }
}

@Composable
internal fun Arrow() = Icon(LiftIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Menu(description: String, entries: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(LiftIcons.More, description) }
        DropdownMenu(open, { open = false }) { entries.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { open = false; action() }) } }
    }
}

@Composable
internal fun Confirm(title: String, text: String, yes: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onYes() }) { Text(yes) } }, dismissButton = { TextButton(onClose) { Text("Cancel") } }, title = { Text(title) }, text = { Text(text) },
)

/** A number with big buttons, for sweaty hands, that can also be typed. Typing starts by replacing the old number. */
@Composable
internal fun NumberBox(title: String, value: Double, step: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier, decimals: Boolean = true) {
    var field by remember { mutableStateOf(TextFieldValue(Log.number(value))) }
    // Follows changes from outside, without rewriting what is being typed.
    if ((Log.read(field.text) ?: -1.0).let { kotlin.math.abs(it - value) > 0.02 } && Log.read(field.text) != null) field = TextFieldValue(Log.number(value))
    val buzz = LocalBuzz.current
    fun go(by: Double) { val next = (value + by).coerceIn(0.0, 2000.0); field = TextFieldValue(Log.number(next)); onChange(next); buzz(Buzz.TICK) }
    Column(modifier) {
        Quiet(title)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ go(-step) }, Modifier.size(48.dp), shape = LocalAppStyle.current.buttonShape) { Text("−", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { contentDescription = "$title down" }) }
            OutlinedTextField(
                field,
                { new ->
                    if (new.text.length <= 7) {
                        field = new
                        Log.read(new.text)?.let { onChange(if (decimals) it else Math.floor(it)) }
                    }
                },
                Modifier.weight(1f).padding(horizontal = Space.xs).semantics { contentDescription = title }
                    .onFocusSelect { field = field.copy(selection = TextRange(0, field.text.length)) },
                singleLine = true, isError = Log.read(field.text) == null,
                textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number),
            )
            FilledTonalIconButton({ go(step) }, Modifier.size(48.dp), shape = LocalAppStyle.current.buttonShape) { Text("+", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { contentDescription = "$title up" }) }
        }
    }
}

/** Selecting has to wait for the tap that gave focus, or that tap would undo it. */
@Composable
private fun Modifier.onFocusSelect(select: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val now by rememberUpdatedState(select)
    LaunchedEffect(focused) { if (focused) { kotlinx.coroutines.delay(60); now() } }
    return onFocusChanged { focused = it.isFocused }
}
