package app.liftbeats.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.liftbeats.design.*
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import app.liftbeats.voice.MicGain
import kotlin.math.roundToInt

data class SettingsState(
    val theme: ThemeMode,
    val palette: Palette,
    val style: AppStyle,
    val mic: MicChoice,
    val micGainDb: Int,
    val loudness: LoudnessSettings,
    val duck: DuckSettings,
    /** Null while nobody is talking or no room is open. */
    val talkingDb: Int?,
    val inRoom: Boolean,
    val prefer5Ghz: Boolean,
    val version: String,
    val messages: List<String>,
)

interface SettingsActions {
    fun setTheme(mode: ThemeMode)
    fun setPalette(palette: Palette)
    fun setStyle(style: AppStyle)
    fun setMic(choice: MicChoice)
    fun setMicGain(db: Int)
    fun setLoudness(settings: LoudnessSettings)
    fun setDuck(settings: DuckSettings)
    fun setPrefer5Ghz(on: Boolean)
    fun shareMessages()
}

@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
    verticalArrangement = Arrangement.spacedBy(Space.m),
) {
    ScreenTitle("Settings")
    SectionTitle("Appearance")
    Panel {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { i, mode ->
                SegmentedButton(
                    mode == state.theme, { actions.setTheme(mode) }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size, LocalAppStyle.current.buttonShape),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary, activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveContainerColor = Color.Transparent,
                    ),
                    icon = {},
                ) { Text(mode.label) }
            }
        }
        Colors(state.palette, isDark(state.theme), actions::setPalette)
    }
    SectionTitle("Style")
    Styles(state, actions::setStyle)
    SectionTitle("Microphone")
    Panel {
        val earbuds = state.mic == MicChoice.EARBUDS
        SwitchRow(
            "Use the earbuds' microphone", earbuds, { actions.setMic(if (it) MicChoice.EARBUDS else MicChoice.PHONE) },
            detail = if (earbuds) "Music drops to call quality on most Bluetooth earbuds while you talk."
            else "Using the phone's microphone. Music keeps full quality.",
        )
        val gain = state.micGainDb
        LevelSlider("Microphone volume", if (gain == 0) "Normal" else "%+d dB".format(gain), gain, MicGain.RANGE, actions::setMicGain)
        Text(
            "How loud friends hear you. The talking volume beep is not affected.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SectionTitle("Music while friends talk")
    Panel {
        val d = state.duck
        SwitchRow("Lower my music", d.enabled, { actions.setDuck(d.copy(enabled = it)) }, detail = "Only on this phone, while a friend's voice is coming in.")
        if (d.enabled) LevelSlider("Lower by", "${d.reductionDb} dB", d.reductionDb, DuckSettings.RANGE) { actions.setDuck(d.copy(reductionDb = it)) }
    }
    SectionTitle("Talking volume")
    Loudness(state, actions::setLoudness)
    SectionTitle("Connection")
    Panel {
        SwitchRow(
            "Create rooms on 5 GHz", state.prefer5Ghz, actions::setPrefer5Ghz,
            detail = "Less Bluetooth interference, but some phones cannot join. Applies to the next room.",
        )
    }
    SectionTitle("Help")
    Panel {
        InfoRow("Version", state.version)
        if (state.messages.isEmpty()) {
            Text("Connection messages appear here after you create or join a room.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            QuietButton("Share these messages", actions::shareMessages, Modifier.fillMaxWidth(), LiftIcons.Share)
            state.messages.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Each card is drawn in its own style, in the current colours. */
@Composable
private fun Styles(state: SettingsState, onPick: (AppStyle) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        AppStyle.entries.forEach { style ->
            val selected = style == state.style
            LiftTheme(state.theme, state.palette, style) {
                Column(
                    Modifier.width(132.dp).clip(MaterialTheme.shapes.medium)
                        .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .selectable(selected, role = Role.RadioButton) { onPick(style) }.padding(Space.m),
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    CoverArt("Lift Beats", Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
                    Box(Modifier.height(32.dp).clearAndSetSemantics {}, Alignment.CenterStart) { StyledTitle("Beats", small = true) }
                    Text(style.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
            }
        }
    }
    Text(state.style.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Colors(current: Palette, dark: Boolean, onPick: (Palette) -> Unit) = Row(Modifier.fillMaxWidth()) {
    Palette.entries.forEach { p ->
        Column(
            Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                .selectable(p == current, role = Role.RadioButton) { onPick(p) }.padding(vertical = Space.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val ring = if (p == current) MaterialTheme.colorScheme.onSurface else Color.Transparent
            Box(Modifier.size(44.dp).border(2.dp, ring, CircleShape).padding(6.dp).background(p.accent(dark), CircleShape))
            Text(p.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
    }
}

@Composable
private fun Loudness(state: SettingsState, onChange: (LoudnessSettings) -> Unit) = Panel {
    val l = state.loudness
    SwitchRow("Beep when I talk too loud", l.enabled, { onChange(l.copy(enabled = it)) })
    if (!l.enabled) return@Panel
    val db = state.talkingDb
    val tooLoud = db != null && db >= l.limitDb
    val color = if (tooLoud) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Text(
        when {
            db != null -> "About $db dB"
            state.inRoom -> "Talk to see your level"
            else -> "Open a room to see your level"
        },
        color = color, style = MaterialTheme.typography.titleLarge,
    )
    LinearProgressIndicator(
        { (((db ?: 30) - 30) / 80f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = color,
        trackColor = MaterialTheme.colorScheme.outlineVariant,
    )
    LevelSlider("Beep at", "${l.limitDb} dB", l.limitDb, LoudnessSettings.LIMITS) { onChange(l.copy(limitDb = it)) }
    LevelSlider("Calibration", "%+d dB".format(l.calibrationDb), l.calibrationDb, LoudnessSettings.CALIBRATION) { onChange(l.copy(calibrationDb = it)) }
    Text(
        "Levels are estimates. Adjust the calibration to match a real sound meter.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LevelSlider(title: String, shown: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    InfoRow(title, shown)
    Slider(
        value.toFloat(), { onChange(it.roundToInt()) },
        Modifier.semantics { contentDescription = title; stateDescription = shown },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
    )
}
