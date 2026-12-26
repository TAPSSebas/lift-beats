package app.liftbeats.settings

import androidx.compose.foundation.Image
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
import androidx.compose.ui.res.painterResource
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
import app.liftbeats.voice.VoiceGain

data class SettingsState(
    val theme: ThemeMode,
    val palette: Palette,
    val style: AppStyle,
    val mic: MicChoice,
    val micGainDb: Int,
    val friendsGainDb: Int,
    val musicBoostDb: Int,
    val musicBoostRange: IntRange,
    val musicAllowed: Boolean,
    val folders: List<String>,
    val loudness: LoudnessSettings,
    val duck: DuckSettings,
    /** Null while nobody is talking or no room is open. */
    val talkingDb: Int?,
    val inRoom: Boolean,
    val prefer5Ghz: Boolean,
    val via: Via,
    /** Android may stop the app with the screen off unless the user exempts it. */
    val batteryLimited: Boolean,
    val version: String,
    val messages: List<String>,
    val haptics: Boolean = true,
    val voiceFilter: Boolean = true,
    val echoGuard: Boolean = true,
    val earbudTalk: Boolean = false,
    val sharing: Boolean = false,
)

interface SettingsActions {
    fun setTheme(mode: ThemeMode)
    fun setPalette(palette: Palette)
    fun setStyle(style: AppStyle)
    fun setMic(choice: MicChoice)
    fun setMicGain(db: Int)
    fun setFriendsGain(db: Int)
    fun setMusicBoost(db: Int)
    fun allowMusic()
    fun addFolder()
    fun rescanFolders()
    fun removeFolders()
    fun setLoudness(settings: LoudnessSettings)
    fun setDuck(settings: DuckSettings)
    fun setPrefer5Ghz(on: Boolean)
    fun setHaptics(on: Boolean)
    fun setVoiceFilter(on: Boolean)
    fun setEchoGuard(on: Boolean)
    fun setEarbudTalk(on: Boolean)
    fun setSharing(on: Boolean)
    fun setVia(via: Via)
    fun openBatterySettings()
    fun shareMessages()
}

@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions, modifier: Modifier = Modifier, onStats: () -> Unit = {}, onSpotify: () -> Unit = {}) = Column(
    modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.screen),
    verticalArrangement = Arrangement.spacedBy(Space.m),
) {
    ScreenTitle("Settings")
    Panel {
        MediaRow("Your stats", "Talking, rooms and music", onStats, icon = LiftIcons.Stats) { Icon(LiftIcons.Forward, null) }
        MediaRow("Spotify", "Connect and control it", onSpotify, icon = LiftIcons.Music) { Icon(LiftIcons.Forward, null) }
    }
    SectionTitle("Leaderboard")
    Panel { SwitchRow("Share my numbers", state.sharing, actions::setSharing, detail = "Friends in your room see your name, this week's training and your best lifts. Turning it off removes you from their lists within half a minute.") }
    SectionTitle("Appearance")
    Panel {
        Choices(ThemeMode.entries, state.theme, { it.label }, actions::setTheme)
        Colors(state.palette, isDark(state.theme), actions::setPalette)
        SwitchRow("Vibration", state.haptics, actions::setHaptics, detail = "Short taps for music controls, switches and talking.")
    }
    SectionTitle("Style")
    Styles(state, actions::setStyle)
    SectionTitle("Volume boost")
    Panel {
        LevelSlider("Music", if (state.musicBoostDb == 0) "Normal" else "+${state.musicBoostDb} dB", state.musicBoostDb, state.musicBoostRange, actions::setMusicBoost)
        LevelSlider("Friends' voices", gainText(state.friendsGainDb), state.friendsGainDb, VoiceGain.FRIENDS, actions::setFriendsGain)
        LevelSlider("Microphone volume", gainText(state.micGainDb), state.micGainDb, VoiceGain.MIC, actions::setMicGain)
        Quiet("These go beyond the phone's own volume. Start low: loud sound can damage your hearing. The microphone setting changes how loud friends hear you.")
    }
    SectionTitle("Microphone")
    Panel {
        Choices(MicChoice.entries, state.mic, { when (it) { MicChoice.AUTO -> "Automatic"; MicChoice.EARBUDS -> "Earbuds"; MicChoice.PHONE -> "Phone" } }, actions::setMic)
        Quiet(
            when (state.mic) {
                MicChoice.AUTO -> "Keeps your music at full quality. While music plays on Bluetooth earbuds, the phone's microphone listens, so keep the phone near. Otherwise the earbuds' microphone is used."
                MicChoice.EARBUDS -> "Always the earbuds' microphone. On most Bluetooth earbuds, music drops to phone-call quality while you talk. That is a Bluetooth limit."
                MicChoice.PHONE -> "Always the phone's microphone. Music keeps full quality."
            },
        )
    }
    SectionTitle("Open microphone")
    Panel {
        SwitchRow("Voices only", state.voiceFilter, actions::setVoiceFilter, detail = "Leaves out most other sounds, such as weights being put down.")
        SwitchRow("Stop echo from friends nearby", state.echoGuard, actions::setEchoGuard, detail = "When you stand close together, only the nearest microphone is used for each voice. Everyone needs version 1.1.")
    }
    SectionTitle("Earbud button")
    Panel {
        SwitchRow("Talk with the earbud button", state.earbudTalk, actions::setEarbudTalk, detail = "In a room, the play button on your earbuds talks instead of pausing music.")
        if (state.earbudTalk) Quiet("Hold it to talk and let go to stop. Many wireless earbuds cannot tell the phone that you are holding. On those, press once to talk and once more to stop. It also stops after a few seconds of silence. With an open microphone, a press mutes or unmutes you.")
    }
    SectionTitle("Music while friends talk")
    Panel {
        val d = state.duck
        SwitchRow("Lower my music", d.enabled, { actions.setDuck(d.copy(enabled = it)) }, detail = "Only on this phone, while a friend's voice is coming in.")
        if (d.enabled) LevelSlider("Lower by", "${d.reductionDb} dB", d.reductionDb, DuckSettings.RANGE) { actions.setDuck(d.copy(reductionDb = it)) }
    }
    SectionTitle("Talking volume")
    Loudness(state, actions::setLoudness)
    SectionTitle("Music library")
    Panel {
        if (!state.musicAllowed) {
            Quiet("Lift Beats cannot see the music on this phone yet.")
            QuietButton("Allow access to music", actions::allowMusic, Modifier.fillMaxWidth(), LiftIcons.Music)
        }
        if (state.folders.isNotEmpty()) InfoRow("Added folders", state.folders.joinToString())
        QuietButton("Add a folder", actions::addFolder, Modifier.fillMaxWidth(), LiftIcons.Folder)
        if (state.folders.isNotEmpty()) {
            QuietButton("Look for new songs", actions::rescanFolders, Modifier.fillMaxWidth(), LiftIcons.Again)
            QuietButton("Forget added folders", actions::removeFolders, Modifier.fillMaxWidth())
        }
    }
    SectionTitle("Connection")
    Panel {
        Choices(Via.entries, state.via, { it.label }, actions::setVia)
        Quiet("${state.via.note} Applies to the next room.")
        SwitchRow(
            "Create rooms on 5 GHz", state.prefer5Ghz, actions::setPrefer5Ghz,
            detail = "Less Bluetooth interference, but some phones cannot join. Applies to the next room.",
        )
    }
    if (state.batteryLimited) {
        SectionTitle("Battery")
        Panel {
            Quiet("Android may stop a room when the screen has been off for a while. To prevent that, find Lift Beats in this list and choose Unrestricted or Don't optimize.")
            QuietButton("Open battery settings", actions::openBatterySettings, Modifier.fillMaxWidth())
        }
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
    SectionTitle("Credits")
    Panel {
        Image(painterResource(R.drawable.credits), "Drawing of a grinning rabbit with a carrot", Modifier.align(Alignment.CenterHorizontally).widthIn(max = 280.dp).fillMaxWidth())
        Text("Made by TAPSSebas", Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.bodyLarge)
    }
}

private fun gainText(db: Int) = if (db == 0) "Normal" else "%+d dB".format(db)

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun <T> Choices(all: List<T>, current: T, label: (T) -> String, onPick: (T) -> Unit) = SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
    all.forEachIndexed { i, choice ->
        SegmentedButton(
            choice == current, { onPick(choice) }, SegmentedButtonDefaults.itemShape(i, all.size, LocalAppStyle.current.buttonShape),
            colors = SegmentedButtonDefaults.colors(
                activeContainerColor = MaterialTheme.colorScheme.primary, activeContentColor = MaterialTheme.colorScheme.onPrimary,
                inactiveContainerColor = Color.Transparent,
            ),
            icon = {},
        ) { Text(label(choice), maxLines = 1) }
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
