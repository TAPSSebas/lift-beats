package app.liftbeats.spike

import android.app.AlarmManager
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.AtomicFile
import app.liftbeats.workout.Log
import app.liftbeats.workout.LogFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

data class Training(val log: Log = Log(), val restUntil: Long? = null, val restSec: Int = 0, val problem: String? = null)

/** Keeps the workouts on this phone. Needs no connection of any kind. Use from the main thread. */
class Trainer internal constructor(private val context: Context, private val target: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(target)
    private val _state = MutableStateFlow(load())
    val state = _state.asStateFlow()

    private fun load(): Training = try {
        Training(LogFile.read(file.readFully().decodeToString()))
    } catch (_: FileNotFoundException) {
        Training()
    } catch (e: JSONException) {
        // Never written over: it may still be possible to rescue.
        val kept = target.copyTo(File(target.parentFile, "training-damaged-${System.currentTimeMillis()}.json"))
        Training(problem = "Your saved workouts could not be read (${e.message?.take(60)}). The old file is kept as ${kept.name}. If you have a copy, open it below.")
    }

    /** Saves every change at once. AtomicFile keeps the previous version until the new one is completely on disk. */
    fun change(how: (Log) -> Log) {
        val before = _state.value.log
        val after = how(before)
        if (after == before) return
        _state.update { it.copy(log = after) }
        scope.launch(disk) {
            val failed = try {
                // Writes the newest state, so waiting changes are not lost and nothing older comes last.
                val text = LogFile.write(_state.value.log).toByteArray()
                val out = file.startWrite()
                try { out.write(text); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); throw e }
                null
            } catch (e: IOException) {
                "The last change could not be saved: ${e.message}. Make some space on your phone, then save another set."
            }
            if (failed != null || _state.value.problem?.startsWith("The last") == true) _state.update { it.copy(problem = failed) }
        }
    }

    // --- Rest between sets ---

    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val ring = AlarmManager.OnAlarmListener { restOver() }

    /** The alarm also works with the screen off, as long as Android keeps the app alive, which it does during music and rooms. */
    fun rest(seconds: Int) {
        skipRest()
        _state.update { it.copy(restUntil = System.currentTimeMillis() + seconds * 1000L, restSec = seconds) }
        alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + seconds * 1000L, "liftbeats:rest", ring, Handler(Looper.getMainLooper()))
    }

    fun skipRest() { alarms.cancel(ring); _state.update { it.copy(restUntil = null) } }

    private fun restOver() {
        _state.update { it.copy(restUntil = null) }
        context.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180), -1))
        // Through the music's channel, so it is heard in the earbuds.
        val tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 70) } catch (_: RuntimeException) { return }
        tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
        scope.launch { delay(700); tone.release() }
    }

    companion object {
        private var instance: Trainer? = null
        fun get(context: Context) = instance ?: Trainer(context.applicationContext, File(context.filesDir, "training.json")).also { instance = it }
    }
}
