package app.liftbeats.player

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** Puts the player on the lock screen, in the notification and on headphone buttons. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_music_notification) })
        val open = packageManager.getLaunchIntentForPackage(packageName)
        session = MediaSession.Builder(this, MusicPlayer.get(this).controls)
            .apply { if (open != null) setSessionActivity(PendingIntent.getActivity(this@PlaybackService, 0, open, PendingIntent.FLAG_IMMUTABLE)) }
            .setBitmapLoader(CacheBitmapLoader(CoverLoader(this)))
            .setCallback(object : MediaSession.Callback {
                override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent) = HeadsetButton.handle(intent)

                /** Lets a headphone button continue the last song after the app was closed. */
                override fun onPlaybackResumption(
                    mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    val p = mediaSession.player // Already holds the remembered queue.
                    if (p.mediaItemCount == 0) return Futures.immediateFailedFuture(UnsupportedOperationException())
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(List(p.mediaItemCount) { p.getMediaItemAt(it) }, p.currentMediaItemIndex, p.currentPosition),
                    )
                }
            }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** Swiping the app away stops it, unless music is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (session?.player?.isPlaying != true) stopSelf() }

    override fun onDestroy() {
        session?.release() // The player itself lives as long as the app.
        session = null
        super.onDestroy()
    }
}
