package app.liftbeats.voice

import android.media.AudioDeviceInfo.*
import app.liftbeats.voice.MicChoice.*
import org.junit.Assert.assertEquals
import org.junit.Test

class MicPolicyTest {
    private val phone = TYPE_BUILTIN_MIC
    private val classic = setOf(phone, TYPE_BLUETOOTH_SCO)

    @Test fun `automatic never spoils playing music`() = assertEquals(phone, MicPolicy.pick(AUTO, true, classic))
    @Test fun `automatic uses the earbuds when nothing plays`() = assertEquals(TYPE_BLUETOOTH_SCO, MicPolicy.pick(AUTO, false, classic))
    @Test fun `always earbuds means always`() = assertEquals(TYPE_BLUETOOTH_SCO, MicPolicy.pick(EARBUDS, true, classic))
    @Test fun `phone means phone`() = assertEquals(phone, MicPolicy.pick(PHONE, false, classic + TYPE_WIRED_HEADSET))
    @Test fun `LE Audio and wired microphones are fine with music`() {
        assertEquals(TYPE_BLE_HEADSET, MicPolicy.pick(AUTO, true, classic + TYPE_BLE_HEADSET))
        assertEquals(TYPE_WIRED_HEADSET, MicPolicy.pick(AUTO, true, setOf(phone, TYPE_WIRED_HEADSET)))
        assertEquals(TYPE_USB_HEADSET, MicPolicy.pick(AUTO, true, classic + TYPE_USB_HEADSET))
    }
    @Test fun `falls back to the phone`() = assertEquals(phone, MicPolicy.pick(EARBUDS, true, setOf(phone)))
}
