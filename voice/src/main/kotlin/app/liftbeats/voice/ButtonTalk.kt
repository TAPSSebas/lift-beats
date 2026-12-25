package app.liftbeats.voice

/**
 * Talking with an earbud button. Holding it talks until it is let go. Many wireless earbuds never tell
 * the phone that a button is being held, only that it was pressed, so a short press starts talking and
 * the next press ends it.
 */
class ButtonTalk {
    private var pressedAt = 0L
    private var ending = false

    var talking = false; private set
    /** Talking goes on without a finger on the button. */
    var latched = false; private set

    fun onButton(down: Boolean, nowMs: Long) {
        if (down) {
            ending = talking
            pressedAt = nowMs
            if (!talking) { talking = true; latched = false }
        } else if (talking) {
            if (ending || nowMs - pressedAt >= HOLD_MS) stop() else latched = true
        }
    }

    fun stop() { talking = false; latched = false; ending = false }

    private companion object { const val HOLD_MS = 400L }
}
