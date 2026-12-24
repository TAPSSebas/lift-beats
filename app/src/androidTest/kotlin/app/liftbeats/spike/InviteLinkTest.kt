package app.liftbeats.spike

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.liftbeats.link.HostIdentity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InviteLinkTest {
    private val direct = HostIdentity.create().invite
    private val hotspot = direct.onNetwork("Andr:oid #1 & é", "pass word+12", wpa3 = false)

    @Test fun bothKindsOfInviteSurviveALink() {
        for (i in listOf(direct, hotspot)) {
            val viaWeb = InviteLink.parse(Uri.parse(InviteLink.of(i)))!!
            val button = Uri.parse("liftbeats://join").buildUpon().appendQueryParameter("i", i.encode()).build()
            for (back in listOf(viaWeb, InviteLink.parse(button)!!)) {
                assertEquals(i.networkName, back.networkName); assertEquals(i.passphrase, back.passphrase)
                assertArrayEquals(i.hostKey, back.hostKey); assertArrayEquals(i.token, back.token)
            }
        }
    }

    @Test fun otherLinksAreRefused() {
        val code = direct.encode()
        for (bad in listOf("https://example.com/lift-beats/join/#$code", "https://tapssebas.github.io/lift-beats/join/",
            "http://tapssebas.github.io/lift-beats/join/#$code", "liftbeats://other?i=$code", "mailto:a@b.c", InviteLink.of(direct).dropLast(5)))
            assertNull(bad, InviteLink.parse(Uri.parse(bad)))
        assertNull(InviteLink.parse(null))
    }
}
