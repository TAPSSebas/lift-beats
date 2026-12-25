package app.liftbeats.music

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

/** What Spotify plays, in the place of the mini-player. Tapping it opens the page with all controls. */
@Composable
fun SpotifyBar(state: SpotifyState, actions: MusicActions, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val title = state.title ?: return
    StyledSurface(modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClickLabel = "Open Spotify controls", onClick = onOpen).padding(Space.s), verticalAlignment = Alignment.CenterVertically) {
            SpotifyCover(state, Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(horizontal = Space.m)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf("Spotify", state.artist).filter { it.isNotBlank() }.joinToString(": "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(buzzing(Buzz.TAP, actions::spotifyPlayPause)) { PlayPauseIcon(state.playing) }
            IconButton(buzzing(Buzz.TAP, actions::spotifyNext)) { Icon(LiftIcons.Next, "Next song") }
        }
    }
}

@Composable
private fun SpotifyCover(state: SpotifyState, modifier: Modifier) {
    val cover = state.cover
    if (cover == null) CoverArt(state.title.orEmpty(), modifier)
    else Image(remember(cover) { cover.asImageBitmap() }, null, modifier, contentScale = ContentScale.Crop)
}

/** The way in from the Music screen. */
@Composable
internal fun SpotifyRow(state: SpotifyState, onOpen: () -> Unit) = MediaRow(
    "Spotify",
    when {
        !state.allowed -> "Tap to connect"
        state.title == null -> "Connected, nothing playing"
        else -> listOf(state.title!!, state.artist).filter { it.isNotBlank() }.joinToString(", ")
    },
    onOpen, icon = LiftIcons.Music,
) { Icon(LiftIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
fun SpotifyScreen(state: SpotifyState, actions: MusicActions, onBack: () -> Unit, modifier: Modifier = Modifier) =
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen)) {
        IconButton(onBack, Modifier.offset(x = (-12).dp)) { Icon(LiftIcons.Back, "Back") }
        ScreenTitle("Spotify")
        SpotifyPanel(state, actions)
    }

@Composable
private fun Step(number: Int, text: String) = Text("$number. $text", style = MaterialTheme.typography.bodyLarge)

@Composable
private fun SpotifyPanel(state: SpotifyState, actions: MusicActions) = Panel(Modifier.padding(vertical = Space.m)) {
    when {
        !state.installed -> {
            Text("Spotify is not installed", style = MaterialTheme.typography.titleMedium)
            Quiet("Install the Spotify app and sign in there. Then you can control it from here.")
        }
        !state.allowed -> {
            Text("Connect Spotify", style = MaterialTheme.typography.titleMedium)
            Quiet("You only do this once. Android calls it notification access and warns that the app can read your notifications. Lift Beats has asked Android not to send it any, and only uses it to control Spotify.")
            Step(1, "Tap the button, then turn on Allow notification access.")
            PrimaryButton("Turn on access", actions::connectSpotify, Modifier.fillMaxWidth())
            if (Build.VERSION.SDK_INT >= 33) {
                Text("Did Android refuse?", style = MaterialTheme.typography.titleMedium)
                Quiet("Android blocks this at first for apps that do not come from the Play Store. It then says \"App was denied access\" or \"Restricted setting\". Do step 1 first, or the choice in step 2 will not be there.")
                Step(2, "Open App info, tap the three dots at the top right, and choose Allow restricted settings.")
                QuietButton("Open App info", actions::openAppInfo, Modifier.fillMaxWidth())
                Step(3, "Come back here and do step 1 again.")
            }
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
                    IconButton(buzzing(Buzz.TAP, actions::spotifyPrevious), Modifier.size(56.dp)) { Icon(LiftIcons.Previous, "Previous song", Modifier.size(32.dp)) }
                    FilledIconButton(buzzing(Buzz.TAP, actions::spotifyPlayPause), Modifier.size(64.dp), shape = LocalAppStyle.current.buttonShape) { PlayPauseIcon(state.playing, Modifier.size(32.dp)) }
                    IconButton(buzzing(Buzz.TAP, actions::spotifyNext), Modifier.size(56.dp)) { Icon(LiftIcons.Next, "Next song", Modifier.size(32.dp)) }
                }
            }
            QuietButton("Open Spotify", actions::openSpotify, Modifier.fillMaxWidth())
            Quiet("While friends talk, Android lowers Spotify by its own amount, so your setting in dB and the music boost do not apply to it. Playing without internet needs songs downloaded in Spotify.")
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
