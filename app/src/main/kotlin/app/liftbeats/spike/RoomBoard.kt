package app.liftbeats.spike

import app.liftbeats.workout.Board
import app.liftbeats.workout.Score
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Runs the leaderboard while a room is open. [mine] gives null as long as the user does not share. */
class RoomBoard(private val scope: CoroutineScope, private val mine: () -> Score?) {
    // Sending is not allowed on the main thread, and one at a time keeps the board consistent.
    private val line = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var board: Board? = null
    private var job: Job? = null
    private val _others = MutableStateFlow(emptyList<Score>())
    val others = _others.asStateFlow()

    fun open(hosting: Boolean, send: (ByteArray, String?) -> Unit) {
        close()
        val b = Board(hosting, send).also { board = it }
        job = scope.launch(line) {
            while (true) {
                b.mine = mine()
                b.hello()
                b.tick(now())
                if (board === b) _others.value = b.others(now())
                delay(Board.EVERY_MS)
            }
        }
    }

    fun close() { job?.cancel(); job = null; board = null; _others.value = emptyList() }

    /** True when the message was for the leaderboard. Called from the network thread. */
    fun onMessage(from: String?, data: ByteArray): Boolean {
        if (data.isEmpty() || data[0] != Board.MARK) return false
        val b = board ?: return true
        scope.launch(line) { b.onMessage(from, data, now()); if (board === b) _others.value = b.others(now()) }
        return true
    }

    private fun now() = System.nanoTime() / 1_000_000
}
