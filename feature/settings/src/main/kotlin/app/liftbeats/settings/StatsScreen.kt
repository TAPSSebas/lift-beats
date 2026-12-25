package app.liftbeats.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private enum class Period(val label: String, val days: Int?) { TODAY("Today", 1), WEEK("7 days", 7), ALL("All time", null) }

/** A length of time in a few characters. */
internal fun spell(ms: Long): String {
    val s = ms / 1000
    return when {
        ms in 1..9_999 -> String.format(Locale.US, "%.1f s", ms / 1000.0)
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        else -> "${s / 3600} h ${s / 60 % 60} min"
    }
}

@Composable
fun StatsScreen(stats: Stats, today: Long, onClear: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    var clearing by remember { mutableStateOf(false) }
    val d = stats.total(today, period.days)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Column {
            IconButton(onBack, Modifier.offset(x = (-12).dp)) { Icon(LiftIcons.Back, "Back") }
            ScreenTitle("Your stats")
        }
        if (stats.empty) {
            Note("Nothing here yet. Play some music or talk in a room, then come back.")
            return@Column
        }
        Choices(Period.entries, period, { it.label }, { period = it })
        SectionTitle("Talking")
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Tile("Average level", d.talk.averageDb?.let { "$it dB" } ?: "Unknown", Modifier.weight(1f))
            Tile("Average turn", if (d.talk.turns == 0) "None" else spell(d.talk.ms / d.talk.turns), Modifier.weight(1f))
        }
        Panel {
            InfoRow("Total time talking", spell(d.talk.ms))
            InfoRow("Per room, on average", if (d.rooms == 0) "No rooms" else spell(d.talk.ms / d.rooms))
            InfoRow("Times you spoke", "${d.talk.turns}")
            InfoRow("Loudest", if (d.talk.loudest == 0) "Unknown" else "${d.talk.loudest} dB")
            InfoRow("Too-loud beeps", "${d.talk.beeps}")
            InfoRow("Friends talked", spell(d.friendsMs))
            if (d.talk.averageDb == null && d.talk.ms > 0) Note("Levels are only measured while Beep when I talk too loud is on.")
        }
        if (stats.days.any { it.day > today - 7 && it.talk.ms > 0 }) {
            SectionTitle("Talking per day")
            Panel { Week(stats, today) }
        }
        SectionTitle("Rooms")
        Panel {
            InfoRow("Rooms", "${d.rooms}")
            InfoRow("Time together", spell(d.roomMs))
            InfoRow("Average room", if (d.rooms == 0) "No rooms" else spell(d.roomMs / d.rooms))
        }
        SectionTitle("Music")
        Panel {
            InfoRow("Listened", spell(d.musicMs))
            InfoRow("Of that, in a shared queue", spell(d.togetherMs))
            InfoRow("Songs played", "${d.songs}")
        }
        val top = stats.favourites(5)
        if (top.isNotEmpty()) {
            SectionTitle("Most played, all time")
            Panel { top.forEach { (title, artist, n) -> InfoRow("$title, $artist", if (n == 1) "Once" else "$n times") } }
        }
        Note("These numbers stay on this phone. No sound is ever saved.")
        QuietButton("Clear stats", { clearing = true }, Modifier.fillMaxWidth())
    }
    if (clearing) AlertDialog(
        { clearing = false }, { TextButton({ clearing = false; onClear() }) { Text("Clear") } },
        dismissButton = { TextButton({ clearing = false }) { Text("Cancel") } },
        title = { Text("Clear all stats?") }, text = { Text("This cannot be undone. Your music and settings stay.") },
    )
}

@Composable
private fun Tile(title: String, value: String, modifier: Modifier) = StyledSurface(modifier) {
    Column(Modifier.fillMaxWidth().padding(Space.m).semantics(mergeDescendants = true) {}) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Talking time of the last seven days. Tap a day for its number. */
@Composable
private fun Week(stats: Stats, today: Long) {
    val days = List(7) { i -> (today - 6 + i).let { d -> stats.days.firstOrNull { it.day == d } ?: Day(d) } }
    var picked by rememberSaveable(today) { mutableIntStateOf(6) }
    val most = days.maxOf { it.talk.ms }.coerceAtLeast(1)
    val scheme = MaterialTheme.colorScheme
    fun name(d: Day, style: TextStyle) = LocalDate.ofEpochDay(d.day).dayOfWeek.getDisplayName(style, Locale.ENGLISH)
    InfoRow(if (picked == 6) "Today" else name(days[picked], TextStyle.FULL), spell(days[picked].talk.ms))
    Canvas(
        Modifier.fillMaxWidth().height(120.dp)
            .semantics { contentDescription = days.joinToString { "${name(it, TextStyle.FULL)} ${spell(it.talk.ms)}" } }
            .pointerInput(Unit) { detectTapGestures { picked = (it.x / size.width * 7).toInt().coerceIn(0, 6) } },
    ) {
        val slot = size.width / 7
        val wide = minOf(24.dp.toPx(), slot * 0.6f)
        val round = CornerRadius(4.dp.toPx())
        drawLine(scheme.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        days.forEachIndexed { i, d ->
            if (d.talk.ms == 0L) return@forEachIndexed
            val h = (size.height * d.talk.ms / most).coerceAtLeast(4.dp.toPx())
            val x = slot * i + (slot - wide) / 2
            val bar = Path().apply { addRoundRect(RoundRect(Rect(x, size.height - h, x + wide, size.height), round, round)) }
            drawPath(bar, if (i == picked) scheme.primary else scheme.primary.copy(alpha = 0.45f))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        days.forEachIndexed { i, d ->
            Text(
                name(d, TextStyle.SHORT), Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                color = if (i == picked) scheme.onSurface else scheme.onSurfaceVariant,
            )
        }
    }
}
