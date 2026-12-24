package app.liftbeats.spike

import android.Manifest
import android.net.ConnectivityManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.link.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Finds a room on the real Wi-Fi network, pairs by code, then joins and talks. All on one device, so without Bluetooth. */
class NearbyTest {
    @get:Rule val rights: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)

    @Test fun findPairAndJoinOverTheSameWifi() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeNotNull(context.getSystemService(ConnectivityManager::class.java).wifiNetwork())
        val log = CopyOnWriteArrayList<String>(); val identity = HostIdentity.create()
        val hosting = Nearby(context) { log += it }; val looking = Nearby(context) { log += it }
        lateinit var host: HostSession; val hostCodes = CopyOnWriteArrayList<String>(); val heard = CopyOnWriteArrayList<VoiceFrame>()
        val port = 45_999; val multi = MultiLink().apply { add(UdpLink(hostSocket(port))) }
        host = HostSession(multi, identity, "Hana", object : SessionListener {
            override fun onJoinRequests(requests: List<JoinRequest>) { requests.forEach { hostCodes += it.code; host.answer(it.id, true) } }
            override fun onVoice(frame: VoiceFrame) { heard += frame }
        })
        host.start(); hosting.announce(Announcement(identity.invite, "Hana", true, port))
        try {
            val room = looking.find(identity.invite, 15_000, bluetooth = false)
            assertNotNull("found: $log", room); assertEquals("Hana", room!!.host)
            val (link, peer) = looking.open(room); var code = ""
            lateinit var asking: PairingGuest
            asking = PairingGuest(link, peer, "Gil") { _, c -> code = c; asking.confirm() }
            val answer = withContext(Dispatchers.IO) { asking.run(8_000) }
            assertTrue("$answer", answer is PairingResult.Joined); assertEquals(listOf(code), hostCodes.distinct())
            val guest = GuestSession(link, peer, (answer as PairingResult.Joined).invite, "Gil", object : SessionListener {})
            guest.start()
            try {
                val end = System.currentTimeMillis() + 5_000
                while (heard.isEmpty() && System.currentTimeMillis() < end) { guest.sendVoice(1, false, byteArrayOf(1)); Thread.sleep(50) }
                assertTrue("voice arrives", heard.isNotEmpty())
            } finally { guest.close() }
        } finally { hosting.stopAnnouncing(); host.close() }
    }
}
