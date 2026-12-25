package app.liftbeats.voice

import kotlin.math.roundToInt

/**
 * Adds to a voice packet how loud the sender's microphone really heard it, before any boost. It sits
 * in Opus padding as an extension, which every decoder skips, so older versions still play the packet.
 */
internal object LevelTag {
    private const val EXTENSION = 0x3F // Number 31, with a value of one byte.
    private const val ONE_PADDED_FRAME = 0x41

    fun add(opus: ByteArray, db: Float): ByteArray {
        if (opus.isEmpty() || opus[0].toInt() and 3 != 0) return opus // Only plain packets of one frame.
        val out = ByteArray(opus.size + 4)
        out[0] = (opus[0].toInt() or 3).toByte()
        out[1] = ONE_PADDED_FRAME.toByte()
        out[2] = 2
        opus.copyInto(out, 3, 1)
        out[out.size - 2] = EXTENSION.toByte()
        out[out.size - 1] = (-db).roundToInt().coerceIn(0, 127).toByte()
        return out
    }

    fun read(p: ByteArray): Float? =
        if (p.size >= 5 && p[0].toInt() and 3 == 3 && p[1].toInt() == ONE_PADDED_FRAME && p[2].toInt() == 2 && p[p.size - 2].toInt() == EXTENSION) -p.last().toFloat()
        else null
}
