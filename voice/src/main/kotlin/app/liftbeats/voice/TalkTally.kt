package app.liftbeats.voice

/** How much and how loudly this person talked. Levels are only known while the talking-volume meter is on. */
data class Talk(
    val ms: Long = 0, val turns: Int = 0, val dbSum: Long = 0, val dbFrames: Long = 0, val loudest: Int = 0, val beeps: Int = 0,
) {
    val averageDb get() = if (dbFrames == 0L) null else (dbSum / dbFrames).toInt()
    operator fun plus(o: Talk) = Talk(ms + o.ms, turns + o.turns, dbSum + o.dbSum, dbFrames + o.dbFrames, maxOf(loudest, o.loudest), beeps + o.beeps)
}

/** Counts real talking, not an open microphone in silence. No sound is kept. */
class TalkTally {
    private var sum = Talk()
    private var talking = false

    /** [heard] is the voice gate, which stays open a little after the last word; [loud] is only the voice itself. */
    @Synchronized
    fun onFrame(heard: Boolean, loud: Boolean, db: Int?, beeped: Boolean) {
        if (heard && !talking) sum += Talk(turns = 1)
        // The silence at the end of a sentence was counted while it was not yet known to be the end.
        if (!heard && talking) sum += Talk(ms = -minOf(VoiceGate.HANG_FRAMES * FRAME_MS.toLong(), sum.ms))
        talking = heard
        if (heard) sum += Talk(ms = FRAME_MS.toLong())
        if (loud && db != null) sum += Talk(dbSum = db.toLong(), dbFrames = 1, loudest = db)
        if (beeped) sum += Talk(beeps = 1)
    }

    /** What was added since the last call. */
    @Synchronized
    fun take(): Talk {
        // The part that may still turn out to be silence waits for the next call.
        val open = if (talking) minOf(VoiceGate.HANG_FRAMES * FRAME_MS.toLong(), sum.ms) else 0
        return sum.copy(ms = sum.ms - open).also { sum = Talk(ms = open) }
    }
}
