package app.liftbeats.voice

const val SAMPLE_RATE = 48_000
const val FRAME_MS = 20
const val FRAME_SAMPLES = SAMPLE_RATE / 1000 * FRAME_MS

internal object OpusNative {
    init { System.loadLibrary("liftvoice") }
    external fun encoderCreate(rate: Int, bitrate: Int): Long
    external fun encode(handle: Long, pcm: ShortArray): ByteArray?
    external fun encoderDestroy(handle: Long)
    external fun decoderCreate(rate: Int): Long
    external fun decode(handle: Long, data: ByteArray?, pcm: ShortArray, fec: Boolean): Int
    external fun decoderDestroy(handle: Long)
}

/** Not thread-safe: create, use and close on one thread. */
internal class OpusEncoder(bitrate: Int = 24_000) : AutoCloseable {
    private val handle = OpusNative.encoderCreate(SAMPLE_RATE, bitrate)
    init { check(handle != 0L) { "Opus encoder unavailable" } }
    fun encode(pcm: ShortArray): ByteArray? = OpusNative.encode(handle, pcm)
    override fun close() = OpusNative.encoderDestroy(handle)
}

/** Not thread-safe: create, use and close on one thread. */
internal class OpusDecoder : AutoCloseable {
    private val handle = OpusNative.decoderCreate(SAMPLE_RATE)
    init { check(handle != 0L) { "Opus decoder unavailable" } }
    fun decode(data: ByteArray?, out: ShortArray, fec: Boolean = false): Boolean =
        OpusNative.decode(handle, data, out, fec) == out.size
    override fun close() = OpusNative.decoderDestroy(handle)
}
