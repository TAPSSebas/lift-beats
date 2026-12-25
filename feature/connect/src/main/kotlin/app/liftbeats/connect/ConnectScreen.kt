package app.liftbeats.connect

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.link.JoinRequest
import app.liftbeats.link.Member
import app.liftbeats.link.MemberState
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder

data class ConnectState(
    val name: String,
    val status: String,
    val active: Boolean = false,
    val canRejoin: Boolean = false,
    val inviteCode: String? = null,
    val members: List<Member> = emptyList(),
    val onCall: Boolean = false,
    val openMic: Boolean = false,
    val holding: Boolean = false,
    val friendTalking: Boolean = false,
    val muted: Boolean = false,
    val hosting: Boolean = false,
    /** The ids of friends who can be heard right now. */
    val talking: Set<Int> = emptySet(),
    val friends: Map<String, FriendSound> = emptyMap(),
    val nearby: List<NearbyRoom> = emptyList(),
    val looking: Boolean = false,
    val openToNearby: Boolean = true,
    val requests: List<JoinRequest> = emptyList(),
    val pairing: Pairing? = null,
    val delayMs: Int? = null,
    val elapsedSec: Long = 0,
    val drops: Int = 0,
    /** Null until any voice has arrived. */
    val lostPercent: Double? = null,
    val microphone: String = "off",
    val output: String = "none",
    val shared: SharedMusic = SharedMusic(),
    /** The full-screen button is open, so only touching it talks. */
    val pushOnly: Boolean = false,
) {
    val micLive get() = active && !onCall && if (openMic && !pushOnly) !muted || holding else holding
    /** An open microphone next to a loudspeaker sends friends their own voices back. */
    val echoRisk get() = active && openMic && !muted && output == "Loudspeaker"
}

/** The queue that the whole room hears. [title] is null when it is empty or finished. */
data class SharedMusic(val listening: Boolean = true, val title: String? = null, val detail: String = "", val songs: Int = 0, val preparing: Boolean = false)

/** How one friend sounds on this phone only. */
data class FriendSound(val gainDb: Int = 0, val muted: Boolean = false)

data class NearbyRoom(val key: String, val host: String, val signal: String)

/** Asking to join without an invite. [code] is null until the host's phone answers. */
data class Pairing(val host: String, val code: String?, val confirmed: Boolean)

interface ConnectActions {
    fun rename(name: String)
    fun host()
    fun scan()
    fun rejoin()
    fun shareInvite()
    fun leave()
    fun hold(on: Boolean)
    fun openMic(on: Boolean)
    fun mute(on: Boolean)
    /** Opens or closes the full-screen talk button. */
    fun bigButton(open: Boolean)
    fun setFriend(name: String, sound: FriendSound)
    fun look(on: Boolean)
    fun askToJoin(key: String)
    fun answerPairing(same: Boolean)
    fun answerRequest(id: Long, allow: Boolean)
    fun openToNearby(on: Boolean)
    fun listenAlong(on: Boolean)
}

@Composable
fun ConnectScreen(state: ConnectState, actions: ConnectActions, modifier: Modifier = Modifier, onMusic: () -> Unit = {}) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
    verticalArrangement = Arrangement.spacedBy(Space.m),
) {
    ScreenTitle("Connect")
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (state.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Text(state.status, Modifier.weight(1f).padding(start = Space.s), style = MaterialTheme.typography.titleMedium)
        // At the top, because leaving should never need a search.
        if (state.active) OutlinedButton(actions::leave, shape = LocalAppStyle.current.buttonShape, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) { Text("Leave") }
    }
    if (state.active) Room(state, actions, onMusic) else Lobby(state, actions)
}

@Composable
private fun Lobby(state: ConnectState, actions: ConnectActions) {
    OutlinedTextField(
        state.name, { actions.rename(it.take(30)) }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true,
    )
    PrimaryButton("Create a room", actions::host, Modifier.fillMaxWidth(), LiftIcons.Connect)
    QuietButton("Scan a friend's code", actions::scan, Modifier.fillMaxWidth(), LiftIcons.Scan)
    NearbyRooms(state, actions)
    if (state.canRejoin) QuietButton("Rejoin the last room", actions::rejoin, Modifier.fillMaxWidth(), LiftIcons.Again)
    Text(
        "You can also tap an invite link from a friend. Phones connect directly to each other over Wi-Fi or Bluetooth, so a room needs no internet. Stay near each other.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun NearbyRooms(state: ConnectState, actions: ConnectActions) {
    // Looking uses the radio, so it ends when this screen closes.
    DisposableEffect(Unit) { onDispose { actions.look(false) } }
    QuietButton(
        if (state.looking) "Stop looking" else "Find rooms nearby", { actions.look(!state.looking) }, Modifier.fillMaxWidth(), LiftIcons.Search,
    )
    if (!state.looking) return
    Panel {
        if (state.nearby.isEmpty()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Looking… Your friend has to create a room first.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.nearby.forEach { room -> MediaRow(room.host, room.signal, { actions.askToJoin(room.key) }, icon = LiftIcons.Connect) { Icon(LiftIcons.Forward, null) } }
    }
}

@Composable
private fun Friend(m: Member, state: ConnectState, actions: ConnectActions) {
    val sound = state.friends[m.name] ?: FriendSound()
    var open by rememberSaveable(m.id) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val talking = m.id in state.talking
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Volume for ${m.name}") { open = !open }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(if (talking) scheme.primary else scheme.outline)
        Column(Modifier.weight(1f).padding(horizontal = Space.s)) {
            Text(m.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                when {
                    m.state == MemberState.RECONNECTING -> "Reconnecting"
                    m.onCall -> "On a phone call"
                    sound.muted -> "Muted by you"
                    m.muted -> "Muted"
                    talking -> "Talking"
                    else -> m.rttMs?.let { "${quality(it)} connection, $it ms" } ?: "Here"
                },
                style = MaterialTheme.typography.bodyMedium, color = if (talking) scheme.primary else scheme.onSurfaceVariant,
            )
        }
        Icon(if (sound.muted || m.muted) LiftIcons.MicOff else LiftIcons.Volume, null, Modifier.size(20.dp))
    }
    if (open) {
        LevelSlider(
            "Volume of ${m.name}", if (sound.gainDb == 0) "Normal" else "%+d dB".format(sound.gainDb), sound.gainDb, -20..20,
            { actions.setFriend(m.name, sound.copy(gainDb = it)) },
        )
        SwitchRow("Mute ${m.name}", sound.muted, { actions.setFriend(m.name, sound.copy(muted = it)) }, detail = "Only on this phone.")
    }
}

private fun quality(rtt: Int) = if (rtt < 60) "Strong" else if (rtt < 150) "Good" else "Weak"

/** Dialogs that must appear on any screen, because the other person is waiting. */
@Composable
fun JoinDialogs(state: ConnectState, actions: ConnectActions) {
    state.pairing?.let { p ->
        AlertDialog(
            onDismissRequest = {}, title = { Text(if (p.code == null) "Contacting ${p.host}…" else "Do both phones show this code?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    p.code?.let { Text(it, style = MaterialTheme.typography.displaySmall) }
                    Text(if (p.confirmed) "Waiting for ${p.host} to let you in…" else if (p.code != null) "Compare it with ${p.host}'s phone. If it is different, cancel." else "Stay close to each other.")
                }
            },
            confirmButton = { if (p.code != null && !p.confirmed) TextButton({ actions.answerPairing(true) }) { Text("Same code") } },
            dismissButton = { TextButton({ actions.answerPairing(false) }) { Text("Cancel") } },
        )
    }
    state.requests.firstOrNull()?.let { r ->
        AlertDialog(
            onDismissRequest = {}, title = { Text("${r.name} wants to join") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
                    Text(r.code, style = MaterialTheme.typography.displaySmall)
                    Text("Only allow this if their phone shows the same code.")
                }
            },
            confirmButton = { TextButton({ actions.answerRequest(r.id, true) }) { Text("Allow") } },
            dismissButton = { TextButton({ actions.answerRequest(r.id, false) }) { Text("Refuse") } },
        )
    }
}

@Composable
private fun Room(state: ConnectState, actions: ConnectActions, onMusic: () -> Unit) {
    if (state.openMic) MuteButton(state, talkBuzz(actions::mute)) else TalkButton(state, actions::hold)
    QuietButton("Full-screen talk button", { actions.bigButton(true) }, Modifier.fillMaxWidth(), LiftIcons.Mic)
    Panel {
        SwitchRow("Open microphone", state.openMic, actions::openMic, detail = "Talk without holding the button. Silence is not sent.")
        if (state.echoRisk) Text("Sound is on the loudspeaker, so friends may hear an echo. Use earbuds, or hold to talk.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    // The host's own entry is number 0; a guest's list leaves themself out.
    val friends = state.members.filterNot { state.hosting && it.id == 0 }
    val invite = @Composable {
        state.inviteCode?.let {
            Invite(it, alone = friends.isEmpty(), actions::shareInvite)
            SwitchRow("Let people nearby ask to join", state.openToNearby, actions::openToNearby, detail = "They see your name. You compare a code and decide.")
        }
    }
    if (friends.isEmpty()) invite() // Alone, inviting comes first. After that, the people do.
    if (friends.isNotEmpty()) {
        SectionTitle("In this room")
        Panel { friends.forEach { key(it.id) { Friend(it, state, actions) } } }
    }
    SectionTitle("Listen together")
    Panel {
        val m = state.shared
        if (m.preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (m.title != null) Column {
            Text(m.title, style = MaterialTheme.typography.titleMedium)
            Text(m.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow("Play along", m.listening, actions::listenAlong, detail = "Hear the songs that anyone here adds, at the same moment.")
        QuietButton("Add songs", onMusic, Modifier.fillMaxWidth(), LiftIcons.Plus)
        if (m.title == null) Text(
            "In Music, open the menu next to a song and choose Play for everyone. Friends do not need to have the song. They get a copy that disappears when the room closes.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (friends.isNotEmpty()) invite()
    var details by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { details = !details }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (details) "Hide connection details" else "Show connection details", Modifier.weight(1f))
        Icon(if (details) LiftIcons.Down else LiftIcons.Forward, null)
    }
    if (details) Panel {
        InfoRow("Voice lost", state.lostPercent?.let { "%.1f%%".format(it) } ?: "No voice yet")
        InfoRow("Voice delay, estimated", state.delayMs?.let { "$it ms" } ?: "Not known yet")
        InfoRow("Microphone", state.microphone)
        InfoRow("Sound", state.output)
        InfoRow("Time", "%d:%02d".format(state.elapsedSec / 60, state.elapsedSec % 60))
        InfoRow("Dropouts", "${state.drops}")
    }
}

/** Muting feels the same as letting go of the talk button, and unmuting the same as holding it. */
@Composable
private fun talkBuzz(onMute: (Boolean) -> Unit): (Boolean) -> Unit {
    val buzz = LocalBuzz.current
    return { muted -> onMute(muted); buzz(if (muted) Buzz.TALK_END else Buzz.TALK) }
}

@Composable
private fun TalkButton(state: ConnectState, onHold: (Boolean) -> Unit) {
    val buzz = LocalBuzz.current
    val hold by rememberUpdatedState { on: Boolean ->
        onHold(on)
        if (!state.onCall) buzz(if (on) Buzz.TALK else Buzz.TALK_END)
    }
    val live = state.micLive
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(120.dp).clip(MaterialTheme.shapes.large)
            .background(if (live) scheme.error else scheme.surfaceVariant)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                // A screen reader cannot hold, so there a tap starts and stops talking.
                onClick(if (state.holding) "Stop talking" else "Start talking") { hold(!state.holding); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume() // Consumed so that a moving thumb does not scroll the page.
                    hold(true)
                    try { waitForUpOrCancellation() } finally { hold(false) }
                }
            },
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        val color = if (live) scheme.onError else scheme.onSurface
        Icon(LiftIcons.Mic, null, tint = color)
        Text(
            if (state.onCall) "Paused during call" else if (live) "Microphone live" else "Hold to talk",
            Modifier.padding(start = Space.s), color = color, style = MaterialTheme.typography.titleLarge,
        )
    }
}

@Composable
private fun MuteButton(state: ConnectState, onMute: (Boolean) -> Unit) {
    val live = state.micLive
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(120.dp).clip(MaterialTheme.shapes.large).background(if (live) scheme.error else scheme.surfaceVariant)
            .clickable(enabled = !state.onCall, onClickLabel = if (state.muted) "Unmute" else "Mute", role = Role.Button) { onMute(!state.muted) },
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        val color = if (live) scheme.onError else scheme.onSurface
        Icon(if (live) LiftIcons.Mic else LiftIcons.MicOff, null, tint = color)
        Column(Modifier.padding(start = Space.m)) {
            Text(if (state.onCall) "Paused during call" else if (live) "Microphone live" else "Muted", color = color, style = MaterialTheme.typography.titleLarge)
            if (!state.onCall) Text(if (live) "Tap to mute" else "Tap to talk", color = color, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Invite(code: String, alone: Boolean, onShare: () -> Unit) {
    var show by rememberSaveable(alone) { mutableStateOf(alone) }
    SectionTitle("Invite friends")
    PrimaryButton("Send invite link", onShare, Modifier.fillMaxWidth(), LiftIcons.Share)
    QuietButton(if (show) "Hide code" else "Show code", { show = !show }, Modifier.fillMaxWidth(), LiftIcons.Scan)
    if (show) {
        val qr = remember(code) { BarcodeEncoder().encodeBitmap(code, BarcodeFormat.QR_CODE, 1000, 1000).asImageBitmap() }
        // Always black on white, because many cameras cannot read inverted codes.
        Image(
            qr, "Join code. Only show it to friends.",
            Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium).background(Color.White),
        )
    }
    Text(
        "Anyone with the link or code can join while they are nearby.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Shown on other screens while a room is open, so a live microphone is never hidden. */
@Composable
fun RoomStrip(state: ConnectState, onOpen: () -> Unit, modifier: Modifier = Modifier, onMute: (Boolean) -> Unit = {}) {
    val live = state.micLive
    val scheme = MaterialTheme.colorScheme
    StyledSurface(modifier.fillMaxWidth(), fill = scheme.error.takeIf { live }, contentColor = if (live) scheme.onError else scheme.onSurface) {
        Row(
            Modifier.clickable(onClickLabel = "Open room", onClick = onOpen).heightIn(min = 48.dp).padding(horizontal = Space.m, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (live) LiftIcons.Mic else LiftIcons.Connect, null, Modifier.size(20.dp))
            Text(
                if (live) "Microphone live" else if (state.openMic && state.muted) "You are muted" else state.status,
                Modifier.weight(1f).padding(start = Space.s), style = MaterialTheme.typography.bodyLarge,
            )
            val mute = talkBuzz(onMute)
            if (state.openMic) TextButton({ mute(!state.muted) }, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) { Text(if (state.muted) "Unmute" else "Mute") }
        }
    }
}
