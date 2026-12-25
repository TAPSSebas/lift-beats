package app.liftbeats.connect

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The whole screen is the talk button, and the screen stays on. Only a long slide leaves it. */
@Composable
fun TalkScreen(state: ConnectState, onHold: (Boolean) -> Unit, friendLevel: () -> Float, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val buzz = LocalBuzz.current
    val hold by rememberUpdatedState { on: Boolean ->
        onHold(on)
        if (!state.onCall) buzz(if (on) Buzz.TALK else Buzz.TALK_END)
    }
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; onHold(false) }
    }
    val live = state.micLive
    val scheme = MaterialTheme.colorScheme
    val ink = if (live) scheme.onError else scheme.onBackground
    Box(
        modifier.fillMaxSize().background(if (live) scheme.error else scheme.background)
            .semantics {
                contentDescription = "Talk"
                role = Role.Button
                onClick(if (state.holding) "Stop talking" else "Start talking") { hold(!state.holding); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown() // The slider below takes its own touches first.
                    hold(true)
                    // A second finger, or a palm, must not end it. Only an empty screen does.
                    try { do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed }) } finally { hold(false) }
                }
            },
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
            VoiceWave(state.friendTalking, friendLevel, Modifier.fillMaxWidth())
            Spacer(Modifier.height(Space.m))
            SlideToClose(ink, onClose)
            Spacer(Modifier.weight(1f))
            Icon(if (live) LiftIcons.Mic else LiftIcons.MicOff, null, Modifier.size(120.dp), tint = ink)
            Spacer(Modifier.height(Space.l))
            Text(
                if (state.onCall) "Paused during call" else if (live) "Microphone live" else "Touch anywhere to talk",
                color = ink, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Space.s))
            Text(if (live) "Let go to stop" else state.status, color = ink, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun SlideToClose(ink: androidx.compose.ui.graphics.Color, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val place = remember { Animatable(0f) }
    val close by rememberUpdatedState(onClose)
    BoxWithConstraints(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().height(64.dp).clip(MaterialTheme.shapes.large).background(ink.copy(alpha = 0.12f))
            .semantics(mergeDescendants = true) { contentDescription = "Slide to close"; onClick("Close") { close(); true } }
            // Touching the track never talks, so that closing is quiet.
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        Alignment.CenterStart,
    ) {
        val end = constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
        Text("Slide to close", Modifier.fillMaxWidth().clearAndSetSemantics {}, color = ink, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        Box(
            Modifier.offset { IntOffset(place.value.roundToInt(), 0) }.size(64.dp).padding(4.dp).clip(MaterialTheme.shapes.large).background(ink)
                .pointerInput(end) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (place.value >= end * 0.9f) close() else scope.launch { place.animateTo(0f) } },
                        onDragCancel = { scope.launch { place.animateTo(0f) } },
                    ) { change, by -> change.consume(); scope.launch { place.snapTo((place.value + by).coerceIn(0f, end)) } }
                },
            Alignment.Center,
        ) { Icon(LiftIcons.Forward, null, tint = if (ink == MaterialTheme.colorScheme.onError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.background) }
    }
}
