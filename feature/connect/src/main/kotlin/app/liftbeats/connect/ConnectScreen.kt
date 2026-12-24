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
    val elapsedSec: Long = 0,
    val drops: Int = 0,
    /** Null until any voice has arrived. */
    val lostPercent: Double? = null,
    val microphone: String = "off",
    val output: String = "none",
) {
    val micLive get() = active && !onCall && (openMic || holding)
}

interface ConnectActions {
    fun rename(name: String)
    fun host()
    fun scan()
    fun rejoin()
    fun shareInvite()
    fun leave()
    fun hold(on: Boolean)
    fun openMic(on: Boolean)
}

@Composable
fun ConnectScreen(state: ConnectState, actions: ConnectActions, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
    verticalArrangement = Arrangement.spacedBy(Space.m),
) {
    ScreenTitle("Connect")
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (state.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Text(state.status, Modifier.padding(start = Space.s), style = MaterialTheme.typography.titleMedium)
    }
    if (state.active) Room(state, actions) else Lobby(state, actions)
}

@Composable
private fun Lobby(state: ConnectState, actions: ConnectActions) {
    OutlinedTextField(
        state.name, { actions.rename(it.take(30)) }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true,
    )
    PrimaryButton("Create a room", actions::host, Modifier.fillMaxWidth(), LiftIcons.Connect)
    QuietButton("Scan a friend's code", actions::scan, Modifier.fillMaxWidth(), LiftIcons.Scan)
    if (state.canRejoin) QuietButton("Rejoin the last room", actions::rejoin, Modifier.fillMaxWidth(), LiftIcons.Again)
    Text(
        "You can also tap an invite link from a friend. Phones connect directly to each other, so a room needs no internet. Keep Wi-Fi on and stay nearby.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Room(state: ConnectState, actions: ConnectActions) {
    TalkButton(state, actions::hold)
    Panel {
        SwitchRow("Open microphone", state.openMic, actions::openMic, detail = "Talk without holding the button. Use earbuds to avoid echo.")
    }
    state.inviteCode?.let { Invite(it, alone = state.members.size <= 1, actions::shareInvite) }
    if (state.members.isNotEmpty()) {
        SectionTitle("In this room")
        Panel {
            state.members.forEach {
                InfoRow(it.name, if (it.state == MemberState.RECONNECTING) "Reconnecting" else it.rttMs?.let { ms -> "$ms ms" } ?: "Here")
            }
        }
    }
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
        InfoRow("Friend", if (state.friendTalking) "Talking" else "Quiet")
        InfoRow("Microphone", state.microphone)
        InfoRow("Sound", state.output)
        InfoRow("Time", "%d:%02d".format(state.elapsedSec / 60, state.elapsedSec % 60))
        InfoRow("Dropouts", "${state.drops}")
    }
    QuietButton("Leave", actions::leave, Modifier.fillMaxWidth())
}

@Composable
private fun TalkButton(state: ConnectState, onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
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
fun RoomStrip(state: ConnectState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val live = state.micLive
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (live) scheme.error else scheme.surfaceVariant, contentColor = if (live) scheme.onError else scheme.onSurface,
    ) {
        Row(
            Modifier.clickable(onClickLabel = "Open room", onClick = onOpen).heightIn(min = 48.dp).padding(horizontal = Space.m, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (live) LiftIcons.Mic else LiftIcons.Connect, null, Modifier.size(20.dp))
            Text(if (live) "Microphone live" else state.status, Modifier.padding(start = Space.s), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
