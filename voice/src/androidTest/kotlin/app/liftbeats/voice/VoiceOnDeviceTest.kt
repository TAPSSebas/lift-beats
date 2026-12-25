package app.liftbeats.voice

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.link.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Runs the native codec and the real microphone, encryption, UDP and speaker path on one device. */
@RunWith(AndroidJUnit4::class)
class VoiceOnDeviceTest {
    @get:Rule val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private fun tone(frame: Int) = ShortArray(FRAME_SAMPLES) {
        (8000 * sin(2 * PI * 440 * (frame * FRAME_SAMPLES + it) / SAMPLE_RATE)).toInt().toShort()
    }
    private fun ShortArray.rms() = sqrt(sumOf { it.toDouble() * it } / size)

    @Test fun opusKeepsSoundAndRecoversALostFrame() {
        OpusEncoder().use { enc -> OpusDecoder().use { dec ->
            val out = ShortArray(FRAME_SAMPLES)
            val plain = List(30) { enc.encode(tone(it))!! }
            // Tagged as they are sent, so this also shows that the decoder skips the tag.
            val packets = plain.map { LevelTag.add(it, -15f) }
            assertTrue(packets.indices.all { packets[it].size == plain[it].size + 4 && LevelTag.read(packets[it]) == -15f })
            assertTrue("packets are compact", packets.all { it.size in 1..200 })
            for (i in 0 until 20) assertTrue(dec.decode(packets[i], out))
            assertTrue("tone survives, rms ${out.rms()}", out.rms() > 3000)
            assertTrue(dec.decode(packets[21], out, fec = true))
            assertTrue("lost frame is filled, rms ${out.rms()}", out.rms() > 1000)
            assertTrue(dec.decode(null, out))
            assertFalse("junk is refused, not a crash", dec.decode(ByteArray(0), out))
        } }
    }

    @Test fun microphoneReachesTheOtherEndAndIsPlayed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val errors = CopyOnWriteArrayList<String>()
        val identity = HostIdentity.create()
        val loop = InetAddress.getLoopbackAddress()
        val hostSocket = DatagramSocket(0, loop)
        val address = InetSocketAddress(loop, hostSocket.localPort)
        lateinit var guest: GuestSession
        val speaker = VoiceEngine(context, { _, _, _ -> }, {}, { errors += it })
        val talker = VoiceEngine(context, { seq, last, opus -> guest.sendVoice(seq, last, opus) }, {}, { errors += it })
        val ends = CopyOnWriteArrayList<Boolean>()
        var joined = false
        val host = HostSession(UdpLink(hostSocket), identity, "Host", object : SessionListener {
            override fun onVoice(frame: VoiceFrame) { speaker.onVoice(frame); ends += frame.last }
        })
        guest = GuestSession(UdpLink(DatagramSocket(0, loop)), address, identity.invite, "Guest", object : SessionListener {
            override fun onState(state: SessionState, reason: CloseReason?) { if (state == SessionState.CONNECTED) joined = true }
        })
        try {
            host.start(); guest.start(); speaker.start(); talker.start()
            val end = System.currentTimeMillis() + 5000
            while (!joined && System.currentTimeMillis() < end) Thread.sleep(20)
            assertTrue("joined", joined)
            talker.setTalking(true); Thread.sleep(3000); talker.setTalking(false); Thread.sleep(700)
            assertEquals(emptyList<String>(), errors.toList())
            val s = speaker.stats()
            assertTrue("about 150 frames expected: $s", s.framesPlayed > 100)
            assertEquals("exactly one end marker", 1, ends.count { it })
            val after = ends.size; Thread.sleep(300)
            assertEquals("microphone really stops", after, ends.size)
        } finally {
            talker.stop(); speaker.stop(); guest.close(); host.close()
        }
    }
}
