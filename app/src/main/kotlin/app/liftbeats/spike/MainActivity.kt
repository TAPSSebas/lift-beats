package app.liftbeats.spike

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.liftbeats.link.Invite
import app.liftbeats.link.MemberState
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlin.math.roundToInt

/** Bare test screen. The real interface is Phase 2. */
class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<SpikeService?>(null)
    private var notice by mutableStateOf<String?>(null)
    private lateinit var store: Store
    private var afterPermission: (() -> Unit)? = null
    private var linked by mutableStateOf<Invite?>(null)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as SpikeService.LocalBinder).service
        }
        override fun onServiceDisconnected(name: ComponentName) { service = null }
    }

    private val required: List<String>
        get() = listOf(Manifest.permission.RECORD_AUDIO) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = afterPermission
        afterPermission = null
        if (missing().isEmpty()) next?.invoke()
        else notice = "Lift Beats needs Microphone and Nearby devices to work. Allow them in Android Settings, under Apps."
    }

    private val scan = registerForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@registerForActivityResult
        val invite = Invite.decode(text)
        if (invite == null) notice = "That is not a Lift Beats code." else join(invite)
    }

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val title = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Selected song"
        withService { it.playMusic(uri, title) }
    }

    private fun missing() = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** Runs [block] with permissions granted and the service in the foreground, so it survives screen-off. */
    private fun withService(block: (SpikeService) -> Unit) {
        notice = null
        val go: () -> Unit = {
            service?.let { SpikeService.start(this); block(it) } ?: run { notice = "Still starting. Try again." }
        }
        if (missing().isEmpty()) go() else {
            afterPermission = go
            permissions.launch(
                (required + if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS)
                else listOf(Manifest.permission.ACCESS_COARSE_LOCATION)).toTypedArray(),
            )
        }
    }

    private fun join(invite: Invite) = withService { it.join(invite) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val invite = InviteLink.parse(intent.data)
        if (invite == null) notice = "That invite link is incomplete or damaged. Ask your friend to send it again." else linked = invite
    }

    private fun shareInvite(invite: Invite) {
        val text = "Join my Lift Beats room: ${InviteLink.of(invite)}"
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "Send invite"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Every preset is dark, so the system icons must always be light.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        store = Store(this)
        if (savedInstanceState == null) openLink(intent) // Not again after a rotation.
        bindService(Intent(this, SpikeService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent {
            var palette by remember { mutableStateOf(store.palette) }
            MaterialTheme(palette.scheme) {
                Surface(Modifier.fillMaxSize()) {
                    service?.let { s -> Screen(s, palette) { palette = it; store.palette = it } }
                }
            }
        }
    }

    override fun onDestroy() { unbindService(connection); super.onDestroy() }

    @Composable
    private fun Screen(s: SpikeService, palette: Palette, onPalette: (Palette) -> Unit) {
        val ui by s.ui.collectAsState()
        linked?.let { invite ->
            // Always ask: anyone can send a link, and joining lets the others hear you once you talk.
            AlertDialog(
                onDismissRequest = { linked = null },
                title = { Text("Join this room?") },
                text = {
                    Text(
                        if (ui.active) "Leave your current room first, then open the link again."
                        else "Only join if you know who sent the link. You need to be near each other.",
                    )
                },
                confirmButton = {
                    TextButton({ linked = null; if (!ui.active) join(invite) }) { Text(if (ui.active) "OK" else "Join") }
                },
                dismissButton = { if (!ui.active) TextButton({ linked = null }) { Text("Cancel") } },
            )
        }
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Lift Beats link test", style = MaterialTheme.typography.headlineSmall)
            Text(ui.status, style = MaterialTheme.typography.titleMedium)
            notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (ui.active) Active(s, ui) else Idle(s)
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                val earbuds = ui.mic == MicChoice.EARBUDS
                Switch(earbuds, { s.setMic(if (it) MicChoice.EARBUDS else MicChoice.PHONE) })
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Use earbuds' microphone")
                    Text(
                        if (earbuds) "Music drops to call quality on most Bluetooth earbuds while you talk"
                        else "Using the phone's microphone; music stays full quality",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            HorizontalDivider()
            Loudness(s, ui)
            HorizontalDivider()
            Colors(palette, onPalette)
            HorizontalDivider()
            Text(ui.musicTitle ?: "No song chosen")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ pick.launch(arrayOf("audio/*", "application/ogg")) }) { Text("Choose song") }
                if (ui.musicTitle != null) {
                    Button({ withService { it.toggleMusic() } }) { Text(if (ui.musicPlaying) "Pause" else "Play") }
                }
            }
            HorizontalDivider()
            if (ui.log.isNotEmpty()) {
                OutlinedButton({
                    val text = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Lift Beats ${BuildConfig.VERSION_NAME}: ${ui.status}\n" + ui.log.joinToString("\n"))
                    startActivity(Intent.createChooser(text, "Share messages"))
                }) { Text("Share these messages") }
            }
            ui.log.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }

    @Composable
    private fun Idle(s: SpikeService) {
        var name by remember { mutableStateOf(store.name) }
        OutlinedTextField(name, { name = it.take(30); store.name = name }, label = { Text("Your name") }, singleLine = true)
        Button({ withService { it.host() } }, Modifier.fillMaxWidth()) { Text("Create network") }
        Button({
            notice = null
            scan.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
                    .setOrientationLocked(false).setPrompt("Scan the code on your friend's phone"),
            )
        }, Modifier.fillMaxWidth()) { Text("Join by scanning") }
        var five by remember { mutableStateOf(store.prefer5Ghz) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(five, { five = it; store.prefer5Ghz = it })
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Create on 5 GHz")
                Text("Less Bluetooth interference, but some phones cannot join", style = MaterialTheme.typography.bodySmall)
            }
        }
        val last = remember(s) { store.lastHost }
        if (last != null) OutlinedButton({ join(last) }, Modifier.fillMaxWidth()) { Text("Rejoin last host") }
    }

    @Composable
    private fun Active(s: SpikeService, ui: UiState) {
        ui.inviteCode?.let { code ->
            val qr: Bitmap = remember(code) { BarcodeEncoder().encodeBitmap(code, BarcodeFormat.QR_CODE, 1000, 1000) }
            Image(
                qr.asImageBitmap(), "Join code. Only show it to friends.",
                Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).background(Color.White),
            )
            Button({ Invite.decode(code)?.let(::shareInvite) }, Modifier.fillMaxWidth()) { Text("Send invite link") }
            Text("Anyone with the link can join while they are nearby.", style = MaterialTheme.typography.bodySmall)
        }
        ui.members.forEach {
            val detail = if (it.state == MemberState.RECONNECTING) "reconnecting" else it.rttMs?.let { ms -> "$ms ms round trip" } ?: ""
            Text("${it.name}  $detail")
        }
        val live = !ui.onCall && (ui.holding || ui.openMic)
        Box(
            Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(28.dp))
                .background(if (live) Palette.ALERT else MaterialTheme.colorScheme.surfaceVariant)
                .pointerInput(s) {
                    awaitEachGesture {
                        awaitFirstDown()
                        s.setHolding(true)
                        try { waitForUpOrCancellation() } finally { s.setHolding(false) }
                    }
                },
            Alignment.Center,
        ) { Text(if (ui.onCall) "Paused during call" else if (live) "Microphone live" else "Hold to talk", color = if (live) Color.Black else Color.White) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(ui.openMic, { s.setOpenMic(it) })
            Spacer(Modifier.width(12.dp))
            Text("Open microphone (use headphones)")
        }
        ui.stats?.let {
            val total = it.framesPlayed + it.framesLost
            val loss = if (total == 0L) "no voice yet" else "%.1f%% lost".format(it.framesLost * 100.0 / total)
            Text("Voice: $loss, ${it.bufferMs} ms buffered${if (ui.friendTalking) ", friend talking" else ""}")
            Text("Microphone: ${SpikeService.micName(it.micType)}")
            Text("Output: ${SpikeService.outputName(it.outputType)}")
        }
        Text("Time ${ui.elapsedSec / 60}:${"%02d".format(ui.elapsedSec % 60)}, drops ${ui.drops}")
        OutlinedButton({ s.leave() }, Modifier.fillMaxWidth()) { Text("Leave") }
    }

    @Composable
    private fun Colors(current: Palette, onPick: (Palette) -> Unit) {
        Text("Colors")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Palette.entries.forEach { p ->
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp))
                        .selectable(selected = p == current, role = Role.RadioButton) { onPick(p) }.padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ring = if (p == current) MaterialTheme.colorScheme.onSurface else Color.Transparent
                    Box(Modifier.size(48.dp).border(3.dp, ring, CircleShape).padding(6.dp).background(p.accent, CircleShape))
                    Text(p.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    @Composable
    private fun Loudness(s: SpikeService, ui: UiState) {
        val l = ui.loudness
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(l.enabled, { s.setLoudness(l.copy(enabled = it)) })
            Spacer(Modifier.width(12.dp))
            Text("Beep when I talk too loud")
        }
        if (!l.enabled) return
        val db = ui.talkingDb
        val tooLoud = db != null && db >= l.limitDb
        val color = if (tooLoud) Palette.ALERT else MaterialTheme.colorScheme.primary
        Text(if (db == null) "Talk to see your level" else "About $db dB", color = color, style = MaterialTheme.typography.titleLarge)
        LinearProgressIndicator({ (((db ?: 30) - 30) / 80f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = color)
        Text("Beep at ${l.limitDb} dB")
        Slider(
            l.limitDb.toFloat(), { s.setLoudness(l.copy(limitDb = it.roundToInt())) },
            valueRange = LoudnessSettings.LIMITS.toRange(),
        )
        Text("Calibration ${"%+d".format(l.calibrationDb)} dB (match a real sound meter)", style = MaterialTheme.typography.bodySmall)
        Slider(
            l.calibrationDb.toFloat(), { s.setLoudness(l.copy(calibrationDb = it.roundToInt())) },
            valueRange = LoudnessSettings.CALIBRATION.toRange(),
        )
    }

    private fun IntRange.toRange() = first.toFloat()..last.toFloat()
}
