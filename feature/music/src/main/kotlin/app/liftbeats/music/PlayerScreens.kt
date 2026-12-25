package app.liftbeats.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.library.clock
import app.liftbeats.library.songCount
import app.liftbeats.player.PlayerState
import app.liftbeats.player.Repeat
import kotlinx.coroutines.delay

@Composable
fun MiniPlayer(state: PlayerState, actions: MusicActions, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val song = state.song ?: return
    StyledSurface(modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClickLabel = "Open player", onClick = onOpen).padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
            SongArt(song, Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(horizontal = Space.m)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.shared?.let { it.note ?: "${song.artist}, for everyone" } ?: song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(buzzing(Buzz.TAP, actions::playPause)) { PlayPauseIcon(state.playing) }
            IconButton(buzzing(Buzz.TAP, actions::next)) { Icon(LiftIcons.Next, "Next song") }
        }
    }
}

@Composable
internal fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) =
    Icon(if (playing) LiftIcons.Pause else LiftIcons.Play, if (playing) "Pause" else "Play", modifier)

@Composable
fun PlayerScreen(state: PlayerState, actions: MusicActions, onQueue: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val song = state.song ?: return LaunchedEffect(Unit) { onBack() }
    val buzz = LocalBuzz.current
    var position by remember { mutableLongStateOf(actions.positionMs()) }
    var duration by remember { mutableLongStateOf(actions.durationMs()) }
    var volume by remember { mutableFloatStateOf(actions.volume()) }
    LaunchedEffect(song.id) {
        // Also follows the phone's volume buttons.
        while (true) { position = actions.positionMs(); duration = actions.durationMs(); volume = actions.volume(); delay(500) }
    }
    val controls = @Composable {
        Column(Modifier.fillMaxWidth()) {
            Text(song.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            state.shared?.let { Text(it.note ?: "Playing for everyone, added by ${it.addedBy.getOrNull(state.index) ?: "a friend"}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
            Text("${song.artist}, ${song.album}", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScrubBar(song.id, position, duration, { position = it; actions.seekTo(it) }, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val on = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.shared != null) Spacer(Modifier.size(48.dp)) else IconToggleButton(state.shuffle, buzzing(actions::setShuffle), colors = on) { Icon(LiftIcons.Shuffle, if (state.shuffle) "Shuffle is on" else "Shuffle is off") }
            IconButton(buzzing(Buzz.TAP, actions::previous), Modifier.size(56.dp)) { Icon(LiftIcons.Previous, "Previous song", Modifier.size(32.dp)) }
            FilledIconButton(buzzing(Buzz.TAP, actions::playPause), Modifier.size(76.dp), shape = LocalAppStyle.current.buttonShape) { PlayPauseIcon(state.playing, Modifier.size(36.dp)) }
            IconButton(buzzing(Buzz.TAP, actions::next), Modifier.size(56.dp)) { Icon(LiftIcons.Next, "Next song", Modifier.size(32.dp)) }
            if (state.shared != null) Spacer(Modifier.size(48.dp)) else IconToggleButton(state.repeat != Repeat.OFF, { val next = Repeat.entries[(state.repeat.ordinal + 1) % 3]; actions.setRepeat(next); buzz(if (next == Repeat.OFF) Buzz.OFF else Buzz.ON) }, colors = on) {
                Icon(
                    if (state.repeat == Repeat.ONE) LiftIcons.RepeatOne else LiftIcons.Repeat,
                    when (state.repeat) { Repeat.OFF -> "Repeat is off"; Repeat.ALL -> "Repeating all"; Repeat.ONE -> "Repeating this song" },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(LiftIcons.Volume, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(volume, { volume = it; actions.setVolume(it) }, Modifier.padding(start = Space.m).semantics { contentDescription = "Volume" })
        }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.m), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) {
            IconButton(onBack) { Icon(LiftIcons.Down, "Close player") }
            Spacer(Modifier.weight(1f))
            IconButton(onQueue) { Icon(LiftIcons.Queue, "Queue") }
        }
        if (isLowWindow()) Row(horizontalArrangement = Arrangement.spacedBy(Space.l), verticalAlignment = Alignment.CenterVertically) {
            SongArt(song, Modifier.weight(0.6f).aspectRatio(1f).clip(MaterialTheme.shapes.large), 900)
            Column(Modifier.weight(1f), Arrangement.spacedBy(Space.s)) { controls() }
        } else {
            SongArt(song, Modifier.widthIn(max = minOf(320.dp, windowHeight() * 0.36f)).fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.large), 900)
            controls()
        }
    }
}

@Composable
fun QueueScreen(state: PlayerState, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    if (state.queue.isEmpty()) return LaunchedEffect(Unit) { onBack() }
    val list = rememberLazyListState(state.index)
    LazyColumn(modifier.fillMaxSize(), list, PaddingValues(Space.screen)) {
        item {
            IconButton(onBack) { Icon(LiftIcons.Back, "Back") }
            ScreenTitle(if (state.shared != null) "Shared queue" else "Queue") { if (state.shared != null) TextButton(actions::clearSharedQueue) { Text("Clear") } }
            Text(songCount(state.queue.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(state.queue) { i, song ->
            MediaRow(song.title, (if (i == state.index) "Now playing" else song.artist) + (state.shared?.addedBy?.getOrNull(i)?.let { ", added by $it" } ?: ""), { actions.playAt(i) }, art = { SongArt(song, it) }) {
                if (i == state.index) StatusDot(MaterialTheme.colorScheme.primary)
                Menu(
                    "Options for ${song.title}",
                    listOfNotNull(
                        ("Move up" to { actions.moveInQueue(i, -1) }).takeIf { i > 0 },
                        ("Move down" to { actions.moveInQueue(i, 1) }).takeIf { i < state.queue.lastIndex },
                        "Remove from queue" to { actions.removeFromQueue(i) },
                    ),
                )
            }
        }
    }
}
