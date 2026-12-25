package app.liftbeats.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import app.liftbeats.link.VoiceFrame
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

data class VoiceStats(
    val framesPlayed: Long, val framesLost: Long, val bufferMs: Int,
    /** An [AudioDeviceInfo] type. A2DP means full quality; SCO means call quality. */
    val outputType: Int?,
    /** The microphone in use, or null while it is closed. */
    val micType: Int?,
)

/**
 * Microphone to Opus, and Opus to speaker. The earbuds' microphone is preferred. Its call-style
 * Bluetooth link is only held while talking and for a few seconds after, so music recovers.
 */
class VoiceEngine(
    context: Context,
    private val send: (seq: Int, last: Boolean, opus: ByteArray) -> Unit,
    /** The senders who can be heard right now. */
    private val onTalking: (Set<Int>) -> Unit,
    private val onError: (String) -> Unit,
    private val onRoute: (AudioDeviceInfo?) -> Unit = {},
    private val meter: LoudnessMeter = LoudnessMeter(LoudnessSettings(enabled = false)),
) {
    private class Speaker {
        val buffer = JitterBuffer()
        var decoder: OpusDecoder? = null
        val gain = VoiceGain(VoiceGain.FRIENDS)
        var quiet = QUIET_AFTER
        var fade = 1f
        @Volatile var gainDb = 0
        @Volatile var muted = false
    }

    private val route = MicRoute(context, { output?.preferredDevice = it; onRoute(it) }, onError)
    @Volatile private var input: AudioRecord? = null
    private val speakers = ConcurrentHashMap<Int, Speaker>()
    private val beep = Beep()
    private val on = Beep(Beep.ON)
    private val off = Beep(Beep.OFF)
    private val guard = EchoGuard()
    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    @Volatile private var running = false
    private var wantTalk = false
    @Volatile private var skipSilence = false
    @Volatile private var output: AudioTrack? = null

    fun start() {
        if (running) return
        running = true
        thread(name = "lift-voice-in") { guarded("Microphone stopped") { captureLoop() } }
        thread(name = "lift-voice-out") { guarded("Voice playback stopped") { playbackLoop() } }
    }

    fun stop() = lock.withLock { running = false; wantTalk = false; wake.signalAll() }

    /**
     * The microphone is only open while [talk] is true. With [skipSilence] it only sends when it
     * hears a voice, for a microphone that stays open.
     */
    fun setTalking(talk: Boolean, skipSilence: Boolean = false) =
        lock.withLock { wantTalk = talk; this.skipSilence = skipSilence; wake.signalAll() }

    /** Lets the user hear that the microphone went on or off. */
    fun cue(live: Boolean) = (if (live) on else off).play()

    /** An open microphone only sends voices. */
    @Volatile var voicesOnly = false

    /** Friends who stand close together do not hear their own voices back. */
    var echoGuard: Boolean by guard::enabled

    /** Volume and mute for one friend, on this phone only. */
    fun setFriend(id: Int, gainDb: Int, muted: Boolean) { speaker(id).let { it.gainDb = gainDb; it.muted = muted } }

    /** Numbers about this person's own talking. */
    val tally = TalkTally()

    /** True while this phone is really sending voice. */
    @Volatile var sending = false; private set

    var micChoice: MicChoice by route::choice

    /** Tells the automatic microphone choice whether there is music to protect. */
    var musicPlaying: Boolean by route::musicPlaying

    /** Louder or quieter friends, in [VoiceGain.FRIENDS]. */
    @Volatile var friendsGainDb = 0

    /** How loud friends sound right now, from 0 to 1. */
    @Volatile var friendLevel = 0f; private set

    private val gain = VoiceGain(VoiceGain.MIC)
    /** Louder (above 0) or quieter for friends, in [VoiceGain.MIC]. */
    var micGainDb: Int by gain::db

    fun onVoice(frame: VoiceFrame) { if (running) speaker(frame.sender).buffer.push(frame) }

    private fun speaker(id: Int) = speakers.getOrPut(id) { Speaker() }

    fun stats(): VoiceStats {
        val b = speakers.values.map { it.buffer }
        return VoiceStats(b.sumOf { it.played }, b.sumOf { it.lost }, (b.maxOfOrNull { it.depth } ?: 0) * FRAME_MS,
            output?.routedDevice?.type, input?.routedDevice?.type)
    }

    private inline fun guarded(what: String, block: () -> Unit) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        try { block() } catch (e: Exception) { if (running) onError("$what: ${e.message ?: e.javaClass.simpleName}") }
    }

    private fun talking() = lock.withLock { running && wantTalk }

    private fun captureLoop() {
        route.start()
        try { capture() } finally { route.stop() }
    }

    private fun capture() {
        OpusEncoder().use { encoder ->
            var seq = 0
            var stalls = 0
            val pcm = ShortArray(FRAME_SAMPLES)
            val gate = VoiceGate()
            val lead = ArrayDeque<Pair<ShortArray, Float>>()
            while (true) {
                lock.withLock {
                    var hold = ROUTE_HOLD_NANOS
                    while (running && !wantTalk && route.active && hold > 0) hold = wake.awaitNanos(hold)
                }
                if (!talking()) route.release()
                lock.withLock { while (running && !wantTalk) wake.await() }
                if (!running) return
                // The meter needs a microphone without automatic gain, which would hide loud talking.
                val metering = meter.settings.enabled
                val version = route.version
                val device = route.prepare(::talking)
                if (!talking()) continue // Released before the earbuds were ready.
                val record = openMicrophone(metering, device)
                val effects = listOfNotNull(
                    if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null,
                    if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null,
                    if (!metering && AutomaticGainControl.isAvailable()) AutomaticGainControl.create(record.audioSessionId) else null,
                ).onEach { it.enabled = true }
                try {
                    record.startRecording()
                    input = record
                    check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "another app is using it" }
                    var last = false
                    gate.reset()
                    guard.micOpened()
                    lead.clear()
                    do {
                        if (!fill(record, pcm)) {
                            check(++stalls <= MAX_STALLS) { "no sound arrived" }
                            break // Reopen it.
                        }
                        stalls = 0
                        val tooLoud = meter.onFrame(pcm) // Before the gain: it judges the real voice.
                        if (tooLoud) beep.play()
                        val db = levelDb(pcm)
                        gate.voicesOnly = voicesOnly
                        val friend = guard.onMic(pcm, db)
                        // While the button is held, the user decides what is sent.
                        val heard = gate.isOpen(pcm, db) && !(friend && skipSilence)
                        tally.onFrame(heard, gate.loud, meter.levelDb, tooLoud)
                        last = !talking()
                        val open = !skipSilence || heard
                        gain.apply(pcm)
                        if (open) {
                            while (lead.isNotEmpty()) lead.removeFirst().let { (early, level) -> encoder.encode(early)?.let { send(seq++, false, LevelTag.add(it, level)) } }
                            encoder.encode(pcm)?.let { send(seq++, last, LevelTag.add(it, db)) }
                            sending = !last
                        } else {
                            // One frame marked as the last, so friends know at once that the talking is over.
                            if (sending) encoder.encode(pcm)?.let { send(seq++, true, it) }
                            sending = false
                            if (lead.size == VoiceGate.LEAD_FRAMES) lead.removeFirst()
                            if (friend) lead.clear() else lead += pcm.copyOf() to db
                        }
                    } while (!last && metering == meter.settings.enabled && version == route.version)
                } finally {
                    input = null
                    sending = false
                    meter.reset()
                    effects.forEach { it.release() }
                    record.release()
                }
            }
        }
    }

    /** Returns false if the microphone delivers nothing for a while. A plain blocking read would hang for ever. */
    private fun fill(record: AudioRecord, pcm: ShortArray): Boolean {
        var filled = 0
        var lastData = System.nanoTime()
        while (filled < pcm.size) {
            val n = record.read(pcm, filled, pcm.size - filled, AudioRecord.READ_NON_BLOCKING)
            check(n >= 0) { "read error $n" }
            if (n > 0) { filled += n; lastData = System.nanoTime(); continue }
            if (System.nanoTime() - lastData > STALL_NANOS) return false
            Thread.sleep(3)
        }
        return true
    }

    @SuppressLint("MissingPermission") // The service refuses to start without RECORD_AUDIO.
    private fun openMicrophone(metering: Boolean, device: AudioDeviceInfo?): AudioRecord {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord.Builder()
            .setAudioSource(
                if (metering) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build(),
            )
            .setBufferSizeInBytes(maxOf(min, FRAME_SAMPLES * 2 * 2))
            .build()
        if (device != null) record.preferredDevice = device
        return record
    }

    private fun playbackLoop() {
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                // Media usage keeps voice on the same high-quality output as the music.
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setBufferSizeInBytes(maxOf(min, FRAME_SAMPLES * 2 * 2))
            .build()
        output = track
        val sum = IntArray(FRAME_SAMPLES)
        val one = ShortArray(FRAME_SAMPLES)
        val out = ShortArray(FRAME_SAMPLES)
        var talking = emptySet<Int>()
        try {
            track.play()
            while (running) {
                sum.fill(0)
                var heard = false
                for ((id, s) in speakers) {
                    var level: Float? = null
                    val ok = when (val next = s.buffer.pop()) {
                        JitterBuffer.Out.Silence -> false
                        is JitterBuffer.Out.Play -> { level = LevelTag.read(next.frame.opus); s.decoder().decode(next.frame.opus, one) }
                        is JitterBuffer.Out.Lost -> s.decoder().decode(next.next?.opus, one, fec = next.next != null)
                    }
                    val own = guard.onFriend(id, one.takeIf { ok }, if (ok) level ?: levelDb(one) else 0f)
                    // Fades within one frame, because a sudden stop would click.
                    val from = s.fade
                    s.fade = if (own) 0f else 1f
                    if (from != s.fade) for (i in one.indices) one[i] = (one[i] * (from + (s.fade - from) * i / one.size)).toInt().toShort()
                    if (ok && !s.muted && (from > 0 || s.fade > 0)) {
                        heard = true
                        s.quiet = 0
                        s.gain.db = friendsGainDb + s.gainDb
                        s.gain.apply(one)
                        for (i in sum.indices) sum[i] += one[i].toInt()
                    } else if (s.quiet < QUIET_AFTER) s.quiet++
                    if ((s.quiet < QUIET_AFTER) != (id in talking)) {
                        talking = if (id in talking) talking - id else talking + id
                        onTalking(talking)
                    }
                }
                friendLevel = if (heard) voiceLevel(sum) else 0f // Before the beep joins in.
                beep.addTo(sum); on.addTo(sum); off.addTo(sum)
                for (i in out.indices) out[i] = sum[i].coerceIn(-32768, 32767).toShort()
                val n = track.write(out, 0, out.size) // Blocks, which sets the pace of this loop.
                check(n >= 0) { "write error $n" }
            }
        } finally {
            output = null
            track.release()
            speakers.values.forEach { it.decoder?.close(); it.decoder = null }
        }
    }

    private fun Speaker.decoder() = decoder ?: OpusDecoder().also { decoder = it }

    private companion object {
        const val QUIET_AFTER = 25 // Half a second.
        const val ROUTE_HOLD_NANOS = 5_000_000_000L
        const val STALL_NANOS = 700_000_000L
        const val MAX_STALLS = 4
    }
}
