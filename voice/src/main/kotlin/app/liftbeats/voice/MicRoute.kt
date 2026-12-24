package app.liftbeats.voice

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicInteger

/**
 * Chooses the microphone. Bluetooth earbuds only offer theirs over a call-style link, so while it
 * is open the music has to use that link too; [onRoute] says which output to play on (null means
 * Android's normal choice).
 */
internal class MicRoute(
    context: Context,
    private val onRoute: (AudioDeviceInfo?) -> Unit,
    private val onNotice: (String) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val changes = AtomicInteger()
    private var bluetooth: AudioDeviceInfo? = null

    /** Changes whenever the best microphone may have changed, so an open one can be reopened. */
    val version get() = changes.get()

    @Volatile var choice = MicChoice.AUTO
        set(v) { if (field != v) { field = v; changes.incrementAndGet() } }

    /**
     * Music that starts takes full quality back at once. When it stops, the microphone in use stays
     * until the next time the user talks, so a pause does not interrupt a sentence.
     */
    @Volatile var musicPlaying = false
        set(v) { val started = v && !field; field = v; if (started && active && choice == MicChoice.AUTO) changes.incrementAndGet() }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = check(added)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = check(removed)
        private fun check(d: Array<out AudioDeviceInfo>) { if (d.any { it.type in HEADSETS && it.isSource }) changes.incrementAndGet() }
    }

    fun start() = audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))

    fun stop() { audio.unregisterAudioDeviceCallback(devices); release() }

    /** Prepares the chosen microphone and returns the input to record from. May wait for the earbuds. */
    fun prepare(keepWaiting: () -> Boolean): AudioDeviceInfo? {
        val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val builtIn = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val links = audio.availableCommunicationDevices.filter { it.type in BLUETOOTH }
        val pick = MicPolicy.pick(choice, musicPlaying, (inputs.map { it.type }.filter { it !in BLUETOOTH } + links.map { it.type }).toSet())
        val target = links.firstOrNull { it.type == pick }
        if (target == null) {
            release()
            return inputs.firstOrNull { it.type == pick } ?: builtIn
        }
        if (bluetooth?.id != target.id || audio.communicationDevice?.id != target.id) {
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            val end = System.nanoTime() + CONNECT_NANOS
            var up = audio.setCommunicationDevice(target)
            while (up && audio.communicationDevice?.id != target.id) {
                if (System.nanoTime() > end || !keepWaiting()) up = false else Thread.sleep(30)
            }
            if (!up) {
                release()
                if (keepWaiting()) onNotice("The earbuds' microphone did not connect; using the phone's")
                return builtIn
            }
            bluetooth = target
            onRoute(target)
        }
        return audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == target.type }
    }

    /** Gives the earbuds back to full-quality music. */
    fun release() {
        if (audio.mode == AudioManager.MODE_IN_COMMUNICATION) {
            audio.clearCommunicationDevice()
            audio.mode = AudioManager.MODE_NORMAL
        }
        if (bluetooth != null) { bluetooth = null; onRoute(null) }
    }

    val active get() = bluetooth != null

    companion object {
        private val BLUETOOTH = listOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val HEADSETS = BLUETOOTH + WIRED
        private const val CONNECT_NANOS = 4_000_000_000L
    }
}
