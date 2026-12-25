package app.liftbeats.player

import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Keeps the player in step with a clock that runs elsewhere, so that several phones play the same
 * moment. Small differences are removed by playing slightly faster or slower, which nobody hears.
 */
@OptIn(UnstableApi::class)
internal class Follower(private val player: ExoPlayer, private val scope: CoroutineScope, private val onChange: () -> Unit) {
    /** [place] says where the music should be now; before [startMs] means that the start is still to come. */
    class Target(val current: MediaItem?, val next: MediaItem?, val playing: Boolean, val startMs: Long, val place: () -> Long)

    /** Paused on this phone only, because earbuds were unplugged or another app took the sound. */
    var heldBack = false
        set(on) { if (field != on) { field = on; onChange() } }
    private var target: Target? = null
    private var job: Job? = null
    private var settleUntil = 0L
    private var nextJumpAt = 0L
    private var jumps = 0
    private val recent = ArrayDeque<Long>()
    /** How long this phone needs before sound follows. Learned, because it differs per phone and earbuds. */
    private class Delay(var ms: Long) { fun learn(off: Long) { ms = (ms - off / 2).coerceIn(0, MAX_LEAD) } }
    private val starting = Delay(100)
    private val jumping = Delay(40)
    private var measuring: Delay? = null

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) heldBack = true
        }
    }

    fun start() {
        heldBack = false
        player.clearMediaItems()
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.pauseAtEndOfMediaItems = true // The shared clock decides when the next song starts.
        player.addListener(listener)
    }

    fun follow(t: Target) {
        target = t
        job?.cancel()
        job = scope.launch { while (true) delay(step()) }
    }

    fun stop() {
        job?.cancel()
        target = null
        player.removeListener(listener)
        player.pause()
        player.setPlaybackSpeed(1f)
        player.pauseAtEndOfMediaItems = false
    }

    /** Returns how long to wait until the next look. */
    private fun step(): Long {
        val t = target ?: return IDLE
        val now = System.nanoTime() / 1_000_000
        if (t.current == null) { player.pause(); return IDLE }
        load(t)
        if (heldBack) { if (player.playWhenReady) player.pause(); return IDLE }
        val place = t.place()
        if (!t.playing || place < t.startMs) {
            if (player.playWhenReady) player.pause()
            if (abs(player.currentPosition - t.startMs) > 50) player.seekTo(t.startMs)
            return if (t.playing) (t.startMs - place).coerceIn(1, IDLE) else IDLE
        }
        if (player.playbackState == Player.STATE_ENDED) return LOOK
        val here = player.currentPosition - place
        if (!player.playWhenReady) {
            if (abs(here - starting.ms) > 40) player.seekTo(place + starting.ms)
            player.play()
            settle(starting, now)
            jumps = 0
            nextJumpAt = 0
        } else if (player.isPlaying && now >= settleUntil) {
            recent += here
            if (recent.size > 5) recent.removeFirst()
            val off = recent.sorted()[recent.size / 2] // One odd reading must not cause a skip.
            measuring?.learn(off)
            measuring = null
            // Jumps are heard as a skip, so only for large differences and not again and again.
            if (abs(off) > JUMP_MS && now >= nextJumpAt) { speed(1f); player.seekTo(place + jumping.ms); settle(jumping, now); nextJumpAt = now + if (jumps++ < 2) SETTLE else JUMP_EVERY }
            else speed(if (abs(off) < CLOSE_MS) 1f else if (abs(off) < CLOSE_MS * 2 && player.playbackParameters.speed != 1f) player.playbackParameters.speed else 1f - (off / 2_500f).coerceIn(-MAX_BEND, MAX_BEND))
        }
        return LOOK
    }

    private fun settle(delay: Delay, now: Long) { settleUntil = now + SETTLE; measuring = delay; recent.clear() }

    private fun speed(s: Float) { if (abs(player.playbackParameters.speed - s) > 0.004f) player.setPlaybackSpeed(s) }

    private fun load(t: Target) {
        val want = t.current!!
        if (player.currentMediaItem?.mediaId != want.mediaId) {
            val at = player.currentMediaItemIndex
            if (at + 1 < player.mediaItemCount && player.getMediaItemAt(at + 1).mediaId == want.mediaId) player.seekToNextMediaItem() // Already loaded.
            else player.setMediaItem(want, t.place().coerceAtLeast(t.startMs))
            speed(1f)
            player.prepare()
            settleUntil = 0
        } else if (player.playbackState == Player.STATE_IDLE && player.playerError == null) player.prepare()
        val after = player.currentMediaItemIndex + 1
        val loaded = if (after < player.mediaItemCount) player.getMediaItemAt(after).mediaId else null
        if (loaded != t.next?.mediaId) { player.removeMediaItems(after, player.mediaItemCount); t.next?.let(player::addMediaItem) }
    }

    private companion object {
        const val LOOK = 250L
        const val IDLE = 1_000L
        const val SETTLE = 900L // The reported position is not exact right after a start.
        const val CLOSE_MS = 20L
        const val JUMP_MS = 150L
        const val JUMP_EVERY = 6_000L
        const val MAX_LEAD = 400L
        const val MAX_BEND = 0.04f
    }
}
