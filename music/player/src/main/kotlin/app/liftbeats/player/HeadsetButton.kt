package app.liftbeats.player

import android.content.Intent
import android.view.KeyEvent
import androidx.core.content.IntentCompat

/** Lets a room use the play button of earbuds for talking. Every place where Android delivers that button asks here first. */
object HeadsetButton {
    private val KEYS = setOf(KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE)

    /** Null while the button belongs to the music. Called on the main thread, once per press and once per release. */
    var talk: ((down: Boolean) -> Unit)? = null

    /** True when the button was used for talking. Skipping songs is never touched. */
    fun handle(key: KeyEvent): Boolean {
        val t = talk ?: return false
        if (key.keyCode !in KEYS) return false
        if (key.repeatCount == 0) t(key.action == KeyEvent.ACTION_DOWN)
        return true
    }

    fun handle(intent: Intent): Boolean {
        // Android 12 sends the notification's own play button the same way, but with an address attached.
        if (intent.data != null) return false
        val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
        return handle(key)
    }
}
