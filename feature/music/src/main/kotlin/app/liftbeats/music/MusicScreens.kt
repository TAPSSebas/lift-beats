package app.liftbeats.music

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.library.*

private enum class View(val label: String, val group: Group? = null) {
    SONGS("Songs"), PLAYLISTS("Playlists"), ALBUMS("Albums", Group.ALBUMS), ARTISTS("Artists", Group.ARTISTS), FOLDERS("Folders", Group.FOLDERS)
}

@Composable
fun MusicScreen(state: MusicState, actions: MusicActions, onGroup: (Group, String) -> Unit, onPlaylist: (Long) -> Unit, modifier: Modifier = Modifier, onSpotify: () -> Unit = {}) {
    var view by rememberSaveable { mutableStateOf(View.SONGS) }
    var sort by rememberSaveable { mutableStateOf(Sort.TITLE) }
    var query by rememberSaveable { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    val library = state.library.library
    val songs = remember(library, sort, query) { library.search(query, sort) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item { ScreenTitle("Music") { if (state.library.loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } }
        if (state.spotify.installed) item { SpotifyRow(state.spotify, onSpotify) }
        if (!state.library.loading && (!state.library.allowed || library.size == 0)) item { Welcome(state, actions) }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                View.entries.forEach { v -> FilterChip(view == v, { view = v }, { Text(v.label) }) }
            }
        }
        when (view) {
            View.SONGS -> if (library.size > 0) {
                item { SearchAndSort(query, { query = it }, sort) { sort = it } }
                if (songs.isEmpty()) item { Hint("No songs match \"$query\".") } else {
                    item { PlayButtons(songs, state, actions) }
                    songList(songs, state, actions)
                }
            }
            View.PLAYLISTS -> {
                item { QuietButton("New playlist", { naming = true }, Modifier.fillMaxWidth().padding(vertical = Space.s), LiftIcons.Plus) }
                if (state.playlists.all.isEmpty()) item { Hint("Playlists you make appear here. You can also add songs from the menu next to each song.") }
                items(state.playlists.all, key = { it.id }) { p ->
                    MediaRow(p.name, songCount(p.songIds.size), { onPlaylist(p.id) }, icon = LiftIcons.Playlist) { Arrow() }
                }
            }
            else -> {
                val g = view.group!!
                items(library.groups(g), key = { it.name }) { entry ->
                    MediaRow(
                        entry.name, entry.detail, { onGroup(g, entry.name) },
                        icon = when (g) { Group.ALBUMS -> null; Group.ARTISTS -> LiftIcons.Person; Group.FOLDERS -> LiftIcons.Folder },
                        art = if (g == Group.ALBUMS) { m -> SongArt(entry.songs.first(), m) } else null,
                    ) { Arrow() }
                }
            }
        }
    }
    if (naming) NameDialog("New playlist", "", { naming = false }) { name -> actions.changePlaylists { it.create(name) } }
}

@Composable private fun Arrow() = Icon(LiftIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(vertical = Space.m), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Welcome(state: MusicState, actions: MusicActions) = Panel(Modifier.padding(vertical = Space.m)) {
    val denied = !state.library.allowed
    Text(if (denied) "Find your music" else "No music found yet", style = MaterialTheme.typography.titleMedium)
    Text(
        when {
            denied && state.mustOpenSettings -> "Android will not ask again. Turn on Music and audio for Lift Beats in Settings, or add one folder instead."
            denied -> "Lift Beats needs your permission to list the songs on this phone. They never leave it. You can also add just one folder."
            else -> "Copy MP3, WAV, FLAC, AAC, M4A or OGG files to this phone, or add a folder that Android does not show."
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (denied) PrimaryButton(if (state.mustOpenSettings) "Open Android Settings" else "Allow access to music", actions::allowMusic, Modifier.fillMaxWidth(), LiftIcons.Music)
    QuietButton("Add a folder", actions::addFolder, Modifier.fillMaxWidth(), LiftIcons.Folder)
}

@Composable
private fun SearchAndSort(query: String, onQuery: (String) -> Unit, sort: Sort, onSort: (Sort) -> Unit) =
    Row(Modifier.padding(vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            query, onQuery, Modifier.weight(1f), placeholder = { Text("Search") }, singleLine = true, shape = LocalAppStyle.current.buttonShape,
            leadingIcon = { Icon(LiftIcons.Search, null) },
            trailingIcon = if (query.isEmpty()) null else { { IconButton({ onQuery("") }) { Icon(LiftIcons.Close, "Clear search") } } },
        )
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton({ open = true }) { Icon(LiftIcons.Sort, "Sort by ${sort.label}") }
            DropdownMenu(open, { open = false }) {
                Sort.entries.forEach { s -> DropdownMenuItem({ Text(if (s == sort) "${s.label} (current)" else s.label) }, { open = false; onSort(s) }) }
            }
        }
    }

@Composable
private fun PlayButtons(songs: List<Song>, state: MusicState, actions: MusicActions) = if (state.player.shared != null) Column(Modifier.padding(bottom = Space.s)) {
    Text("You are listening together. Tap a song to add it for everyone.", Modifier.padding(vertical = Space.s), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
} else Row(Modifier.padding(bottom = Space.s), Arrangement.spacedBy(Space.s)) {
    PrimaryButton("Play", buzzing(Buzz.TAP) { actions.play(songs, 0) }, Modifier.weight(1f), LiftIcons.Play)
    QuietButton("Shuffle", buzzing(Buzz.TAP) { actions.shuffle(songs) }, Modifier.weight(1f).heightIn(min = 52.dp), LiftIcons.Shuffle)
}

@Composable
private fun ShareAll(songs: List<Song>, actions: MusicActions) =
    QuietButton("Play for everyone", buzzing(Buzz.DONE) { actions.playForEveryone(songs) }, Modifier.fillMaxWidth().padding(bottom = Space.s), LiftIcons.Connect)

private fun LazyListScope.songList(songs: List<Song>, state: MusicState, actions: MusicActions, extra: List<Pair<String, (Song) -> Unit>> = emptyList()) =
    itemsIndexed(songs, key = { _, s -> s.id }) { i, song -> SongRow(song, if (state.player.shared != null) buzzing(Buzz.DONE) { actions.playForEveryone(listOf(song)) } else { { actions.play(songs, i) } }, state, actions, extra) }

@Composable
fun GroupScreen(state: MusicState, group: Group, name: String, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val found = state.library.library.find(group, name)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item {
            IconButton(onBack) { Icon(LiftIcons.Back, "Back") }
            Row(Modifier.padding(bottom = Space.m), verticalAlignment = Alignment.CenterVertically) {
                if (group == Group.ALBUMS && found != null) {
                    SongArt(found.songs.first(), Modifier.size(112.dp).clip(MaterialTheme.shapes.medium), 400)
                    Spacer(Modifier.width(Space.m))
                }
                Heading(name, found?.let { songCount(it.songs.size) } ?: "No longer in your library")
            }
        }
        if (found != null) {
            item { PlayButtons(found.songs, state, actions) }
            if (state.inRoom) item { ShareAll(found.songs, actions) }
            songList(found.songs, state, actions)
        }
    }
}

@Composable
private fun Heading(name: String, detail: String) = Column {
    Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun PlaylistScreen(state: MusicState, id: Long, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val playlist = state.playlists.find(id) ?: return LaunchedEffect(Unit) { onBack() }
    val songs = remember(playlist, state.library.library) { playlist.songIds.mapNotNull(state.library.library::song) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(Space.screen)) {
        item {
            Row {
                IconButton(onBack) { Icon(LiftIcons.Back, "Back") }
                Spacer(Modifier.weight(1f))
                Menu("Playlist options", listOf("Rename" to { renaming = true }, "Delete playlist" to { deleting = true }))
            }
            val missing = playlist.songIds.size - songs.size
            Heading(playlist.name, songCount(songs.size) + if (missing > 0 && !state.library.loading) ", $missing not on this phone now" else "")
            Spacer(Modifier.height(Space.m))
        }
        if (songs.isEmpty()) item { Hint("Add songs from the menu next to any song.") } else {
            item { PlayButtons(songs, state, actions) }
            if (state.inRoom) item { ShareAll(songs, actions) }
            songList(
                songs, state, actions,
                listOf(
                    "Move up" to { s -> actions.changePlaylists { it.move(id, s.id, -1) } },
                    "Move down" to { s -> actions.changePlaylists { it.move(id, s.id, 1) } },
                    "Remove from playlist" to { s -> actions.changePlaylists { it.remove(id, s.id) } },
                ),
            )
        }
    }
    if (renaming) NameDialog("Rename playlist", playlist.name, { renaming = false }) { name -> actions.changePlaylists { it.rename(id, name) } }
    if (deleting) AlertDialog(
        { deleting = false }, { TextButton({ deleting = false; actions.changePlaylists { it.delete(id) } }) { Text("Delete") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        title = { Text("Delete ${playlist.name}?") }, text = { Text("The songs stay on your phone.") },
    )
}

@Composable
private fun SongRow(song: Song, onClick: () -> Unit, state: MusicState, actions: MusicActions, extra: List<Pair<String, (Song) -> Unit>>) {
    var choosing by remember { mutableStateOf(false) }
    MediaRow(song.title, "${song.artist}, ${song.album}", onClick, art = { SongArt(song, it) }) {
        Text(clock(song.durationMs), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Menu(
            "Options for ${song.title}",
            listOfNotNull(
                ("Play for everyone" to buzzing(Buzz.DONE) { actions.playForEveryone(listOf(song)) }).takeIf { state.inRoom },
                ("Play next" to buzzing(Buzz.DONE) { actions.playNext(song) }).takeIf { state.player.shared == null },
                ("Add to queue" to buzzing(Buzz.DONE) { actions.enqueue(song) }).takeIf { state.player.shared == null },
                "Add to playlist" to { choosing = true },
            ) +
                extra.map { (label, action) -> label to { action(song) } },
        )
    }
    if (choosing) PlaylistDialog(state.playlists, { choosing = false }) { id, name ->
        actions.changePlaylists { if (id != null) it.add(id, listOf(song.id)) else it.create(name, listOf(song.id)) }
    }
}

@Composable
internal fun Menu(description: String, entries: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(LiftIcons.More, description) }
        DropdownMenu(open, { open = false }) { entries.forEach { (label, action) -> DropdownMenuItem({ Text(label) }, { open = false; action() }) } }
    }
}

@Composable
private fun NameDialog(title: String, start: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    AlertDialog(
        onClose, { TextButton({ onClose(); onDone(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } }, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true) },
    )
}

/** Picks a playlist by id, or passes a name for a new one. */
@Composable
private fun PlaylistDialog(playlists: Playlists, onClose: () -> Unit, onPick: (Long?, String) -> Unit) {
    if (playlists.all.isEmpty()) return NameDialog("New playlist", "", onClose) { onPick(null, it) }
    var naming by remember { mutableStateOf(false) }
    if (naming) return NameDialog("New playlist", "", onClose) { onPick(null, it) }
    AlertDialog(
        onClose, { TextButton({ naming = true }) { Text("New playlist") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
        title = { Text("Add to playlist") },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(playlists.all, key = { it.id }) { p -> MediaRow(p.name, songCount(p.songIds.size), { onClose(); onPick(p.id, "") }, icon = LiftIcons.Playlist) }
            }
        },
    )
}
