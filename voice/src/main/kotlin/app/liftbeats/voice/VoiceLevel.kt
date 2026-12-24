package app.liftbeats.voice

import kotlin.math.log10

/** How loud a mixed frame sounds, from 0 (silent) to 1 (loud speech). For display only. */
internal fun voiceLevel(frame: IntArray): Float {
    var sum = 0.0
    for (v in frame) sum += v.toDouble() * v
    val dbfs = 10 * log10((sum / frame.size).coerceAtLeast(1.0)) - FULL_SCALE_DB
    return ((dbfs - QUIET_DBFS) / (LOUD_DBFS - QUIET_DBFS)).toFloat().coerceIn(0f, 1f)
}

private const val FULL_SCALE_DB = 90.3 // 32768 squared, in dB.
private const val QUIET_DBFS = -50.0
private const val LOUD_DBFS = -14.0
