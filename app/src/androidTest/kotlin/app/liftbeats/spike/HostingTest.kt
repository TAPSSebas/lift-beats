package app.liftbeats.spike

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.link.HostIdentity
import app.liftbeats.link.Invite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** Creates real networks on the device, by both routes. */
@RunWith(AndroidJUnit4::class)
class HostingTest {
    @get:Rule val nearby: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.NEARBY_WIFI_DEVICES)
    private val log = CopyOnWriteArrayList<String>()

    private fun host(direct: Boolean, check: (Invite, Invite) -> Unit) = runBlocking(Dispatchers.Main) {
        val link = WifiDirectLink(InstrumentationRegistry.getInstrumentation().targetContext, { log += it }, allowDirect = direct)
        val mine = HostIdentity.create().invite
        try {
            println(link.describe())
            val got = link.host(mine)
            assertTrue("network is up: $log", link.isUp(null))
            check(mine, Invite.decode(got.encode())!!)
        } finally {
            link.clear()
            assertFalse("network is closed", link.isUp(null))
            link.release()
        }
    }

    @Test fun wifiDirectStartsOn24Ghz() = host(direct = true) { mine, got ->
        assertEquals(mine.networkName, got.networkName)
        assertTrue("$log", log.any { it.matches(Regex(".*Wi-Fi Direct on 24\\d\\d MHz")) })
    }

    @Test fun hotspotTakesOverWhenWifiDirectIsUnavailable() = host(direct = false) { mine, got ->
        assertNotEquals(mine.networkName, got.networkName)
        assertFalse(got.isWifiDirect)
        assertArrayEquals(mine.hostKey, got.hostKey)
        assertTrue("$log", log.last().contains("local hotspot"))
    }
}
