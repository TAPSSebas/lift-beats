package app.liftbeats.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The only vibrations in the app. They confirm something that is easy to miss without looking:
 * music controls, switches and the microphone. Opening pages, scrolling, lists and typing stay still.
 */
enum class Buzz {
    /** Play, pause and skip. */
    TAP,
    ON,
    OFF,
    /** Landing on a spot in a song, or on the middle or end of a slider. */
    TICK,
    /** The microphone goes live. The strongest one. */
    TALK,
    TALK_END,
    /** Someone joined, or a song went into a queue. */
    DONE,
}

/** Does nothing until the app supplies the phone's vibration motor. */
val LocalBuzz = staticCompositionLocalOf<(Buzz) -> Unit> { {} }

/** The same action, with a vibration. */
@Composable
fun buzzing(kind: Buzz, action: () -> Unit): () -> Unit {
    val buzz = LocalBuzz.current
    return { buzz(kind); action() }
}

/** The same switch, with a vibration for on and for off. */
@Composable
fun buzzing(change: (Boolean) -> Unit): (Boolean) -> Unit {
    val buzz = LocalBuzz.current
    // Afterwards, so that switching vibration itself on can be felt and switching it off is silent.
    return { on -> change(on); buzz(if (on) Buzz.ON else Buzz.OFF) }
}
