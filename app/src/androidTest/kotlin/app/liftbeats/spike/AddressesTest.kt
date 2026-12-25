package app.liftbeats.spike

import org.junit.Assert.assertEquals
import org.junit.Test


/** On the phone itself, because Android reads some patterns differently from a computer. */
class AddressesTest {
    @Test fun addressesDisappearAndTheRestStays() {
        for ((from, to) in listOf(
            "failed to connect to /203.0.113.7:47820 after 5 ms" to "failed to connect to (address) after 5 ms",
            "lost 02:00:5E:10:00:ff now" to "lost (address) now",
            "no route to fe80::1c2d:3eff:fe4a:5b6c%wlan0" to "no route to (address)",
            "12:04:59  Hosting with Wi-Fi Direct on 2437 MHz" to "12:04:59  Hosting with Wi-Fi Direct on 2437 MHz",
            "Lift Beats 1.0: Room open" to "Lift Beats 1.0: Room open",
        )) assertEquals(to, withoutAddresses(from))
    }
}
