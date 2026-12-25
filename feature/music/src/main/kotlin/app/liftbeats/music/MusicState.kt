package app.liftbeats.music

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.liftbeats.design.CoverArt
import app.liftbeats.library.LibraryState
import app.liftbeats.library.Playlists
import app.liftbeats.library.Song
import app.liftbeats.player.PlayerState
import app.liftbeats.player.Repeat
import app.liftbeats.player.SpotifyState

data class MusicState(
    val library: LibraryState, val playlists: Playlists, val player: PlayerState, val mustOpenSettings: Boolean = false,
    val spotify: SpotifyState = SpotifyState(),
    /** Songs can be shared with friends now. */
    val inRoom: Boolean = false,
)

interface MusicActions {
    fun allowMusic()
    fun addFolder()
    fun play(songs: List<Song>, index: Int)
    fun shuffle(songs: List<Song>)
    fun playPause()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun positionMs(): Long
    fun durationMs(): Long
    fun setShuffle(on: Boolean)
    fun setRepeat(repeat: Repeat)
    /** The phone's music volume, from 0 to 1. */
    fun volume(): Float
    fun setVolume(volume: Float)
    fun playNext(song: Song)
    fun enqueue(song: Song)
    fun playAt(index: Int)
    fun removeFromQueue(index: Int)
    fun moveInQueue(index: Int, by: Int)
    /** Adds songs to the queue that the whole room hears. */
    fun playForEveryone(songs: List<Song>)
    fun clearSharedQueue()
    fun changePlaylists(change: (Playlists) -> Playlists)
    fun connectSpotify()
    fun openAppInfo()
    fun openSpotify()
    fun spotifyPlayPause()
    fun spotifyNext()
    fun spotifyPrevious()
    fun spotifyPositionMs(): Long
    fun spotifySeek(ms: Long)
}

/** Loads the cover stored in a song. The app supplies it, so that screens do no file work. */
val LocalArtwork = staticCompositionLocalOf<suspend (songId: String, pixels: Int) -> Bitmap?> { { _, _ -> null } }

/** The song's own cover, or drawn art in the current style when it has none. */
@Composable
fun SongArt(song: Song, modifier: Modifier = Modifier, pixels: Int = 160) {
    val load = LocalArtwork.current
    val cover by produceState<Bitmap?>(null, song.id, pixels) { value = null; value = load(song.id, pixels) }
    Crossfade(cover, modifier, label = "cover") { bitmap ->
        if (bitmap == null) CoverArt(if (song.album == Song.UNKNOWN_ALBUM) song.title else song.album)
        else Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
