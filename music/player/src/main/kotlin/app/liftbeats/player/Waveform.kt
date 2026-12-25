package app.liftbeats.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * How loud each part of a song is, so that quiet parts and drops can be seen. It only decodes a
 * short piece per bar, which is many times cheaper than the whole song, and keeps the answer.
 */
class Waveform(private val context: Context) {
    private val one = Mutex()
    private val dir = File(context.cacheDir, "waves")

    /** [BARS] values from 0 to 1, or null when the file cannot be read. */
    suspend fun of(songId: String): FloatArray? = withContext(Dispatchers.Default) {
        one.withLock {
            val name = MessageDigest.getInstance("SHA-256").digest(songId.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
            val file = File(dir, name)
            file.takeIf { it.length() == BARS.toLong() }?.let { return@withLock it.readBytes().toLevels() }
            val levels = try { measure(Uri.parse(songId)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return@withLock null
            runCatching {
                dir.mkdirs()
                file.writeBytes(ByteArray(BARS) { (levels[it] * 255).toInt().toByte() })
                dir.listFiles()?.takeIf { it.size > MAX_FILES }?.sortedBy { it.lastModified() }?.take(MAX_FILES / 4)?.forEach { it.delete() }
            }
            levels
        }
    }

    private fun ByteArray.toLevels() = FloatArray(size) { (this[it].toInt() and 0xff) / 255f }

    private suspend fun measure(uri: Uri): FloatArray? {
        val source = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            source.setDataSource(context, uri, null)
            val track = (0 until source.trackCount).firstOrNull { source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            source.selectTrack(track)
            val format = source.getTrackFormat(track)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0
            if (duration < 1_000_000) return null
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val sums = DoubleArray(BARS)
            val counts = LongArray(BARS)
            val info = MediaCodec.BufferInfo()
            for (bar in 0 until BARS) {
                coroutineContext.ensureActive()
                source.seekTo(duration * bar / BARS, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var fed = 0
                var heard = 0
                var idle = 0
                while (heard < PIECES && idle < 12) {
                    if (fed < PACKETS) codec.dequeueInputBuffer(2_000).takeIf { it >= 0 }?.let { i ->
                        val size = source.readSampleData(codec.getInputBuffer(i)!!, 0)
                        codec.queueInputBuffer(i, 0, size.coerceAtLeast(0), source.sampleTime.coerceAtLeast(0), 0)
                        if (size < 0) fed = PACKETS else { source.advance(); fed++ }
                    }
                    val o = codec.dequeueOutputBuffer(info, 2_000)
                    if (o < 0) { idle++; continue }
                    idle = 0
                    if (info.size > 0) {
                        val out = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        val float = codec.outputFormat.let { it.containsKey(MediaFormat.KEY_PCM_ENCODING) && it.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }
                        if (float) out.asFloatBuffer().let { b -> while (b.hasRemaining()) { val v = b.get().toDouble(); sums[bar] += v * v; counts[bar]++ } }
                        else out.asShortBuffer().let { b -> while (b.hasRemaining()) { val v = b.get() / 32768.0; sums[bar] += v * v; counts[bar]++ } }
                        heard++
                    }
                    codec.releaseOutputBuffer(o, false)
                }
                codec.flush() // Decoders do not keep the time across a jump, so every bar starts clean.
            }
            return scaled(FloatArray(BARS) { if (counts[it] == 0L) -1f else sqrt(sums[it] / counts[it]).toFloat() })
        } finally {
            codec?.release()
            source.release()
        }
    }

    companion object {
        const val BARS = 120
        private const val PACKETS = 8
        private const val PIECES = 4
        private const val MAX_FILES = 2_000

        /** Fills bars without a measurement from their neighbour and makes the loudest one 1. */
        internal fun scaled(raw: FloatArray): FloatArray? {
            val top = raw.max()
            if (top <= 0f) return null
            var last = 0f
            return FloatArray(raw.size) { i -> if (raw[i] >= 0) last = raw[i] / top; last }
        }
    }
}
