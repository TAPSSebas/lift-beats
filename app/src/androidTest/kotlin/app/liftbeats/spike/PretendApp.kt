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
import app.liftbeats.library.Library
import app.liftbeats.library.LibraryState
import app.liftbeats.library.Playlists
import app.liftbeats.library.Song
import app.liftbeats.music.MusicActions
import app.liftbeats.music.MusicState
import app.liftbeats.player.PlayerState
import app.liftbeats.player.Repeat
import app.liftbeats.settings.Via
import app.liftbeats.settings.SettingsActions
import app.liftbeats.settings.SettingsState
import app.liftbeats.voice.DuckSettings
import app.liftbeats.voice.LoudnessSettings
import app.liftbeats.voice.MicChoice
import java.io.File
import java.lang.reflect.Proxy

private fun song(title: String, artist: String, album: String, folder: String, sec: Long, track: Int) =
    Song("test:$title", title, artist, album, folder, sec * 1000, track)

/** Invented songs, so that the tests do not depend on what is on the phone. */
val SONGS = listOf(
    song("Warm Up Slowly", "Paper Engines", "First Set", "Gym", 201, 1), song("Chalk Dust", "Paper Engines", "First Set", "Gym", 187, 2),
    song("One More Rep", "Paper Engines", "First Set", "Gym", 224, 3), song("Night Tram", "Loma Vey", "Low Lights", "Evening", 252, 1),
    song("Glass Harbour", "Loma Vey", "Low Lights", "Evening", 236, 2), song("Second Wind", "Odd Meridian", "Long Way Up", "Running", 178, 1),
    song("The View From Here, After All of Those Stairs", "Odd Meridian", "Long Way Up", "Running", 305, 2),
)

val PRETEND_MUSIC = MusicState(
    LibraryState(Library(SONGS), loading = false, allowed = true), Playlists().create("Gym mix", listOf(SONGS[0].id, SONGS[5].id)),
    PlayerState(SONGS, 1, playing = true, repeat = Repeat.ALL),
)

/** The whole interface with pretend state, because one phone alone cannot receive a voice. */
@Composable
fun PretendApp(
    mode: ThemeMode, palette: Palette, style: AppStyle, room: ConnectState, music: MusicState = PRETEND_MUSIC,
    musicActions: MusicActions = noActions(), roomActions: ConnectActions = noActions(), level: () -> Float = { 0f },
    stats: app.liftbeats.settings.Stats = app.liftbeats.settings.Stats(),
    train: app.liftbeats.train.TrainState = app.liftbeats.train.TrainState(),
    options: SettingsActions = noActions(),
    training: app.liftbeats.train.TrainActions = noActions(),
) = LiftTheme(mode, palette, style) {
    LiftApp(
        music, musicActions, room, roomActions, level,
        SettingsState(
            mode, palette, style, MicChoice.AUTO, 0, 0, 0, 0..15, true, listOf("Gym"), LoudnessSettings(), DuckSettings(), null, true, false, Via.AUTO, true, "test", emptyList(), sharing = train.log.sharing,
        ),
        options, stats, 20_000, {}, train, training, null, {}, false, {},
    )
}

inline fun <reified T> noActions() =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { self, method, args ->
        when {
            method.name == "equals" -> self === args[0]
            method.name == "hashCode" -> 0
            method.returnType == Long::class.javaPrimitiveType -> 60_000L
            method.returnType == Float::class.javaPrimitiveType -> 0.5f
            else -> null
        }
    } as T

fun Bitmap.saveAs(name: String) {
    val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("pictures")
    File(dir, "$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
}
