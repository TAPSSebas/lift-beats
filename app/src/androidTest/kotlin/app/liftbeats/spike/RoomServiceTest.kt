package app.liftbeats.spike

import android.Manifest
import android.app.NotificationManager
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
}
