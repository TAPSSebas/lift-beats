package app.liftbeats.player

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SpotifyState(
    val installed: Boolean = false,
    /** The user turned on notification access, which Android requires for this. */
    val allowed: Boolean = false,
    /** Null until Spotify has something to play. */
    val title: String? = null,
    val artist: String = "",
    val playing: Boolean = false,
    val cover: Bitmap? = null,
    val durationMs: Long = 0,
)

/**
 * Shows and controls the Spotify app through Android's own media controls. It needs no Spotify
 * account details or internet connection of its own, and never touches Spotify's sound, so boosting
 * it or lowering it by an exact amount is impossible. Use from the main thread.
 */
class Spotify(private val context: Context, private val packageName: String = PACKAGE) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val access = ComponentName(context, MediaAccess::class.java)
    private var controller: MediaController? = null
    private var listening = false
    private var lowered = false

    private val _state = MutableStateFlow(SpotifyState())
    val state = _state.asStateFlow()

    private val changes = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }
    private val updates = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = attach(null)
    }

    /** Asks Android to turn other apps' music down while friends talk. Android decides by how much. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
    ).build()

    /** Call when the app opens: both facts can change outside of it. */
    fun refresh() {
        val allowed = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(access)
        val installed = context.packageManager.getLaunchIntentForPackage(packageName) != null
        _state.value = _state.value.copy(installed = installed, allowed = allowed)
        if (allowed) try {
            if (!listening) { sessions.addOnActiveSessionsChangedListener(changes, access); listening = true }
            pick(sessions.getActiveSessions(access))
        } catch (_: SecurityException) { // Turned off at this very moment.
            stop()
        } else stop()
    }

    private fun stop() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(changes)
        listening = false
        attach(null)
    }

    private fun pick(all: List<MediaController>) {
        val mine = all.filter { it.packageName == packageName }
        attach(mine.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: mine.firstOrNull())
    }

    private fun attach(next: MediaController?) {
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(updates)
            controller = next
            next?.registerCallback(updates)
        }
        publish()
    }

    private fun publish() {
        val data = controller?.metadata
        _state.value = _state.value.copy(
            title = data?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
            artist = data?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING,
            durationMs = data?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0,
            cover = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART),
        )
        if (!_state.value.playing) lower(false)
    }

    fun playPause() { controller?.transportControls?.run { if (_state.value.playing) pause() else play() } }
    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    fun seekTo(ms: Long) { controller?.transportControls?.seekTo(ms) }

    /** Android reports the position now and then; in between it follows from the time passed. */
    val positionMs: Long get() {
        val s = controller?.playbackState ?: return 0
        val since = if (s.state == PlaybackState.STATE_PLAYING) SystemClock.elapsedRealtime() - s.lastPositionUpdateTime else 0
        return (s.position + (since * s.playbackSpeed).toLong()).coerceIn(0, _state.value.durationMs.coerceAtLeast(0))
    }

    /** Only acts while Spotify plays, because asking would otherwise disturb this app's own player. */
    fun lower(on: Boolean) {
        val wanted = on && _state.value.playing
        if (wanted == lowered) return
        lowered = wanted
        if (wanted) audio.requestAudioFocus(focus) else audio.abandonAudioFocusRequest(focus)
    }

    fun openIntent(): Intent? = context.packageManager.getLaunchIntentForPackage(packageName)

    /** Android's switch for this one app. */
    fun accessIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, access.flattenToString())

    companion object {
        const val PACKAGE = "com.spotify.music"

        @SuppressLint("StaticFieldLeak") // Holds the application context only.
        private var instance: Spotify? = null
        fun get(context: Context) = instance ?: Spotify(context.applicationContext).also { instance = it }
    }
}
