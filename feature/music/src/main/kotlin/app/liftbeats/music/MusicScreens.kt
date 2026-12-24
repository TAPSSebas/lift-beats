package app.liftbeats.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.delay

data class NowPlaying(val title: String, val playing: Boolean, val repeat: Boolean)

interface MusicActions {
    fun openFile()
    fun playPause()
    fun seekTo(ms: Long)
    fun setRepeat(on: Boolean)
    fun positionMs(): Long
    fun durationMs(): Long
    fun play(song: Song)
}

@Composable
fun MusicScreen(library: Library, actions: MusicActions, onGroup: (Group, String) -> Unit, modifier: Modifier = Modifier) {
    var group by rememberSaveable { mutableStateOf<Group?>(null) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item { ScreenTitle("Music") }
        if (library.isSample) item {
            Panel(Modifier.padding(vertical = Space.m)) {
                Text("Sample songs", style = MaterialTheme.typography.titleMedium)
                Text(
                    "These only show the layout and cannot play. Your own library comes in a later version. Until then, open a music file.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton("Open a music file", actions::openFile, Modifier.fillMaxWidth(), LiftIcons.Folder)
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                FilterChip(group == null, { group = null }, { Text("Songs") })
                Group.entries.forEach { g -> FilterChip(group == g, { group = g }, { Text(g.label) }) }
            }
        }
        when (val g = group) {
            null -> items(library.songs) { SongRow(it, actions) }
            else -> items(library.groups(g)) { entry ->
                MediaRow(
                    entry.name, entry.detail, { onGroup(g, entry.name) },
                    art = entry.name.takeIf { g == Group.ALBUMS },
                    icon = when (g) { Group.ALBUMS -> null; Group.ARTISTS -> LiftIcons.Person; Group.FOLDERS -> LiftIcons.Folder },
                ) { Icon(LiftIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
fun GroupScreen(library: Library, group: Group, name: String, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val found = library.find(group, name)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item {
            IconButton(onBack) { Icon(LiftIcons.Back, "Back") }
            Row(Modifier.padding(bottom = Space.m), verticalAlignment = Alignment.CenterVertically) {
                if (group == Group.ALBUMS) {
                    DotArt(name, Modifier.size(112.dp).clip(MaterialTheme.shapes.medium))
                    Spacer(Modifier.width(Space.m))
                }
                Column {
                    Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        found?.let { songCount(it.songs.size) + if (library.isSample) ", sample" else "" } ?: "No longer in your library",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(found?.songs.orEmpty()) { SongRow(it, actions) }
    }
}

@Composable
private fun SongRow(song: Song, actions: MusicActions) = MediaRow(
    song.title, "${song.artist}, ${song.album}", { actions.play(song) }, art = song.album,
) { Text(clock(song.durationMs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
fun MiniPlayer(now: NowPlaying, actions: MusicActions, onOpen: () -> Unit, modifier: Modifier = Modifier) = Surface(
    modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor = MaterialTheme.colorScheme.onSurface,
) {
    Row(Modifier.clickable(onClickLabel = "Open player", onClick = onOpen).padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
        DotArt(now.title, Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
        Text(
            now.title, Modifier.weight(1f).padding(horizontal = Space.m), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        IconButton(actions::playPause) { PlayPauseIcon(now.playing) }
    }
}

@Composable
private fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) =
    Icon(if (playing) LiftIcons.Pause else LiftIcons.Play, if (playing) "Pause" else "Play", modifier)

@Composable
fun PlayerScreen(now: NowPlaying, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var position by remember { mutableLongStateOf(actions.positionMs()) }
    var duration by remember { mutableLongStateOf(actions.durationMs()) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(now.title) {
        while (true) { position = actions.positionMs(); duration = actions.durationMs(); delay(500) }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.l), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(onBack, Modifier.align(Alignment.Start)) { Icon(LiftIcons.Down, "Close player") }
        DotArt(now.title, Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(MaterialTheme.shapes.large))
        Text(now.title, Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Column {
            val shown = dragging?.toLong() ?: position
            Slider(
                shown.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)), { dragging = it },
                Modifier.semantics { contentDescription = "Position"; stateDescription = clock(shown) },
                enabled = duration > 0, valueRange = 0f..duration.toFloat().coerceAtLeast(1f),
                onValueChangeFinished = { dragging?.let { position = it.toLong(); actions.seekTo(it.toLong()) }; dragging = null },
            )
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(clock(shown), style = MaterialTheme.typography.bodyMedium)
                Text(clock(duration), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            FilledIconButton(actions::playPause, Modifier.size(80.dp).align(Alignment.Center)) { PlayPauseIcon(now.playing, Modifier.size(36.dp)) }
            IconToggleButton(now.repeat, actions::setRepeat, Modifier.align(Alignment.CenterEnd)) {
                Icon(if (now.repeat) LiftIcons.RepeatOne else LiftIcons.Repeat, "Repeat this song")
            }
        }
    }
}
