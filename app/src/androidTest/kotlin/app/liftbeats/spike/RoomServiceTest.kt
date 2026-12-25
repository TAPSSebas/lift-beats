package app.liftbeats.spike

import android.Manifest
import android.app.NotificationManager
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import app.liftbeats.settings.Via
import org.junit.*
import org.junit.Assert.*

/** Opens and leaves real rooms through the real screens and service. */
class RoomServiceTest {
    @get:Rule(order = 0) val rights: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO, Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN,
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = Store(context)
    private val before = Triple(store.via, store.openMic, store.openToNearby)

    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil("waiting for $text", 25_000) { shown(text) }
    private fun roomNotification() = context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == 1 && it.notification.channelId == "session" }

    private fun openRoom() {
        rule.waitUntil(5_000) { shown("Connect") }
        rule.onNode(hasText("Connect") and isSelectable()).performClick()
        rule.onNodeWithText("Create a room").performClick(); waitFor("Room open")
    }
    private fun leave() {
        rule.onNodeWithText("Leave").performScrollTo().performClick(); waitFor("Create a room")
        rule.waitUntil("notification goes", 5_000) { roomNotification() == null }
    }
    @After fun restore() { store.via = before.first; store.openMic = before.second; store.openToNearby = before.third }

    @Test fun roomOpensMutesFromTheNotificationAndCloses() {
        store.openMic = false
        repeat(2) { // The second time shows that the first was cleaned up completely.
            openRoom()
            rule.onNodeWithText("Hold to talk").assertIsDisplayed()
            rule.onNodeWithText("Open microphone").performScrollTo().performClick(); rule.onNodeWithText("Tap to mute").assertExists()
            rule.waitUntil(3_000) { roomNotification()?.notification?.actions?.any { it.title == "Mute" } == true }
            roomNotification()!!.notification.actions.first { it.title == "Mute" }.actionIntent.send()
            waitFor("Tap to talk")
            rule.onNodeWithText("Open microphone").performScrollTo().performClick()
            leave()
        }
    }

    @Test fun openMicrophoneStartsMuted() { store.openMic = true; openRoom(); rule.onNodeWithText("Tap to talk").assertExists(); leave() }

    /** The virtual phone has Bluetooth but nobody to talk to, so this covers opening, announcing and closing. */
    @Test fun bluetoothOnlyRoomOpensAndCloses() {
        rule.waitUntil(5_000) { shown("Settings") }
        rule.onNode(hasText("Settings") and isSelectable()).performClick()
        rule.onNode(hasText("Bluetooth") and isSelectable()).performScrollTo().performClick(); assertEquals(Via.BLUETOOTH, store.via)
        try { openRoom(); leave() } finally {
            rule.onNode(hasText("Settings") and isSelectable()).performClick()
            rule.onNode(hasText("Automatic") and isSelectable() and hasAnySibling(hasText("Bluetooth"))).performScrollTo().performClick()
        }
    }

    private fun shell(command: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }

    @Test fun earbudButtonTalksInsteadOfPlayingMusic() {
        val old = store.earbudTalk; store.openMic = false
        rule.waitUntil(5_000) { shown("Settings") }
        rule.onNode(hasText("Settings") and isSelectable()).performClick()
        if (!old) rule.onNodeWithText("Talk with the earbud button").performScrollTo().performClick()
        try {
            openRoom()
            // As wireless earbuds do it: straight to the media session, and only a short press.
            shell("cmd media_session dispatch play-pause"); waitFor("Microphone live")
            shell("cmd media_session dispatch play-pause"); waitFor("Hold to talk")
            // As wired earbuds do it: a key that really goes down and up.
            val key = { action: Int -> InstrumentationRegistry.getInstrumentation().sendKeySync(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_HEADSETHOOK)) }
            key(android.view.KeyEvent.ACTION_DOWN); waitFor("Microphone live"); Thread.sleep(700)
            key(android.view.KeyEvent.ACTION_UP); waitFor("Hold to talk")
            // A forgotten microphone closes after some silence.
            shell("cmd media_session dispatch play-pause"); waitFor("Microphone live"); waitFor("Hold to talk")
            leave()
            assertNull("the button is the music's again", app.liftbeats.player.HeadsetButton.talk)
        } finally {
            rule.onNode(hasText("Settings") and isSelectable()).performClick()
            if (!old) rule.onNodeWithText("Talk with the earbud button").performScrollTo().performClick()
        }
    }

    @Test fun wholeScreenTalksAndOnlyASlideLeaves() {
        store.openMic = true; openRoom()
        rule.onNodeWithText("Tap to talk").performClick(); waitFor("Tap to mute")
        rule.onNodeWithText("Full-screen talk button").performScrollTo().performClick()
        waitFor("Touch anywhere to talk") // The open microphone waits.
        val screen = rule.onNodeWithContentDescription("Talk")
        screen.performTouchInput { down(0, percentOffset(0.1f, 0.95f)) }; waitFor("Microphone live")
        screen.performTouchInput { down(1, percentOffset(0.8f, 0.6f)); up(0) }; rule.waitForIdle(); assertTrue("a second finger keeps it on", shown("Microphone live"))
        screen.performTouchInput { up(1) }; waitFor("Touch anywhere to talk")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        val slider = rule.onNodeWithContentDescription("Slide to close")
        slider.performTouchInput { click(center) }
        slider.performTouchInput { swipe(centerLeft.copy(x = 40f), center, 300) }
        rule.waitForIdle(); assertTrue("back, a tap and half a slide do nothing", shown("Touch anywhere to talk"))
        fun staysOn(v: android.view.View): Boolean = v.keepScreenOn || v is android.view.ViewGroup && (0 until v.childCount).any { staysOn(v.getChildAt(it)) }
        assertTrue("the screen stays on", staysOn(rule.activity.window.decorView))
        rule.onRoot().captureToImage().asAndroidBitmap().saveAs("talk-screen")
        slider.performTouchInput { swipe(centerLeft.copy(x = 40f), centerRight.copy(x = right - 5f), 400) }
        waitFor("Tap to mute") // The open microphone is back as it was.
        leave()
    }
}
