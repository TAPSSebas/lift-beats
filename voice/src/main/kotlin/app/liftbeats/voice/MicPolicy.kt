package app.liftbeats.voice

import android.media.AudioDeviceInfo

enum class MicChoice {
    /** The earbuds' microphone, unless that would spoil music that is playing. */
    AUTO,
    EARBUDS,
    PHONE,
}

/** Decides which microphone to use. Kept apart from Android so that every case can be tested. */
internal object MicPolicy {
    /** Both can be recorded from without changing how music is played. */
    private val WIRED = listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)

    /**
     * Returns the device type to record from. Classic Bluetooth (SCO) carries a microphone only
     * over its phone-call link, which drops all sound to call quality, so AUTO avoids it while
     * music plays. LE Audio earbuds do not have that limit.
     */
    fun pick(choice: MicChoice, musicPlaying: Boolean, available: Set<Int>): Int = when {
        choice == MicChoice.PHONE -> AudioDeviceInfo.TYPE_BUILTIN_MIC
        AudioDeviceInfo.TYPE_BLE_HEADSET in available -> AudioDeviceInfo.TYPE_BLE_HEADSET
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO in available && !(choice == MicChoice.AUTO && musicPlaying) -> AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        else -> WIRED.firstOrNull { it in available } ?: AudioDeviceInfo.TYPE_BUILTIN_MIC
    }
}
