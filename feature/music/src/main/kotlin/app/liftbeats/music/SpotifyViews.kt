package app.liftbeats.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.player.SpotifyState
import kotlinx.coroutines.delay

/** What Spotify plays, in the place of the mini-player. Tapping it opens Spotify itself. */
@Composable
fun SpotifyBar(state: SpotifyState, actions: MusicActions, modifier: Modifier = Modifier) {
    val title = state.title ?: return
    StyledSurface(modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClickLabel = "Open Spotify", onClick = actions::openSpotify).padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
            SpotifyCover(state, Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(horizontal = Space.m)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf("Spotify", state.artist).filter { it.isNotBlank() }.joinToString(": "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(actions::spotifyPlayPause) { PlayPauseIcon(state.playing) }
            IconButton(actions::spotifyNext) { Icon(LiftIcons.Next, "Next song") }
        }
    }
}

@Composable
private fun SpotifyCover(state: SpotifyState, modifier: Modifier) {
    val cover = state.cover
    if (cover == null) CoverArt(state.title.orEmpty(), modifier)
    else Image(remember(cover) { cover.asImageBitmap() }, null, modifier, contentScale = ContentScale.Crop)
}

@Composable
internal fun SpotifyPanel(state: SpotifyState, actions: MusicActions) = Panel(Modifier.padding(vertical = Space.m)) {
    when {
        !state.installed -> {
            Text("Spotify is not installed", style = MaterialTheme.typography.titleMedium)
            Quiet("Install the Spotify app and sign in there. Then you can control it from here.")
        }
        !state.allowed -> {
            Text("Control Spotify from here", style = MaterialTheme.typography.titleMedium)
            Quiet("Android calls this notification access. Lift Beats uses it to show and control what Spotify plays. It has asked Android not to send it any notifications.")
            PrimaryButton("Turn on access", actions::connectSpotify, Modifier.fillMaxWidth())
            Quiet("If Android says the setting is restricted: open App info, tap the three dots at the top, choose Allow restricted settings, then try again.")
            QuietButton("Open App info", actions::openAppInfo, Modifier.fillMaxWidth())
        }
        else -> {
            if (state.title == null) {
                Text("Spotify is connected", style = MaterialTheme.typography.titleMedium)
                Quiet("Open Spotify and play something. Then come back.")
            } else {
                SpotifyCover(state, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium))
                Text(state.title!!, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Quiet(state.artist)
                if (state.durationMs > 0) {
                    var position by remember { mutableLongStateOf(actions.spotifyPositionMs()) }
                    LaunchedEffect(state.title) { while (true) { position = actions.spotifyPositionMs(); delay(500) } }
                    ScrubBar(null, position, state.durationMs, { position = it; actions.spotifySeek(it) }, Modifier.fillMaxWidth())
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    IconButton(actions::spotifyPrevious, Modifier.size(56.dp)) { Icon(LiftIcons.Previous, "Previous song", Modifier.size(32.dp)) }
                    FilledIconButton(actions::spotifyPlayPause, Modifier.size(64.dp), shape = LocalAppStyle.current.buttonShape) { PlayPauseIcon(state.playing, Modifier.size(32.dp)) }
                    IconButton(actions::spotifyNext, Modifier.size(56.dp)) { Icon(LiftIcons.Next, "Next song", Modifier.size(32.dp)) }
                }
            }
            QuietButton("Open Spotify", actions::openSpotify, Modifier.fillMaxWidth())
            Quiet("While friends talk, Android lowers Spotify by its own amount, so your setting in dB and the music boost do not apply to it. Playing without internet needs songs downloaded in Spotify.")
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
