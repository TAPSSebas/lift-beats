package app.liftbeats.spike

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.test.platform.app.InstrumentationRegistry
import app.liftbeats.connect.ConnectActions
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.AppStyle
import app.liftbeats.design.LiftTheme
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.music.Library
import app.liftbeats.music.MusicActions
import app.liftbeats.music.NowPlaying
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsState
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import java.io.File
import java.lang.reflect.Proxy

/** The whole interface with pretend state, because one phone alone cannot receive a voice. */
@Composable
fun PretendApp(mode: ThemeMode, palette: Palette, style: AppStyle, room: ConnectState, now: NowPlaying? = null, level: () -> Float = { 0f }) =
    LiftTheme(mode, palette, style) {
        LiftApp(
            Library.SAMPLE, now, room,
            SettingsState(mode, palette, style, MicChoice.EARBUDS, 0, LoudnessSettings(), DuckSettings(), null, true, false, "test", emptyList()),
            level, noActions<MusicActions>(), noActions<ConnectActions>(), noActions<SettingsActions>(), null, {}, false, {},
        )
    }

private inline fun <reified T> noActions() =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
        when {
            method.name == "equals" -> self === args[0]
            method.name == "hashCode" -> 0
            method.returnType == Long::class.javaPrimitiveType -> 60_000L
            else -> null
        }
    } as T

fun Bitmap.saveAs(name: String) {
    val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("pictures")
    File(dir, "$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
}
