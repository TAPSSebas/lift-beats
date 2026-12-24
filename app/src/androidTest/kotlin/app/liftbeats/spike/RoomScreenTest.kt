package app.liftbeats.spike

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.*
import app.liftbeats.design.AppStyle
import app.liftbeats.design.Palette
import app.liftbeats.design.ThemeMode
import app.liftbeats.link.JoinRequest
import app.liftbeats.link.Member
import app.liftbeats.link.MemberState
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class RoomScreenTest {
    @get:Rule val rule = createComposeRule()
    private val me = Member(0, "Me", MemberState.CONNECTED, null)
    private var state by mutableStateOf(ConnectState("Me", "Room open", active = true, hosting = true, openMic = true, members = listOf(me,
        Member(1, "Ana", MemberState.CONNECTED, 18), Member(2, "Bo", MemberState.CONNECTED, 90, muted = true), Member(3, "Cy", MemberState.CONNECTED, 200, onCall = true)), talking = setOf(1)))
    private val calls = mutableListOf<Any>()
    private val actions = object : ConnectActions by noActions<ConnectActions>() {
        override fun mute(on: Boolean) { state = state.copy(muted = on) }
        override fun setFriend(name: String, sound: FriendSound) { state = state.copy(friends = state.friends + (name to sound)) }
        override fun look(on: Boolean) { state = state.copy(looking = on) }
        override fun askToJoin(key: String) { calls += key }
        override fun answerPairing(same: Boolean) { calls += same }
        override fun answerRequest(id: Long, allow: Boolean) { calls += id to allow }
    }
    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs(name) }

    @Before fun open() {
        rule.setContent { PretendApp(ThemeMode.DARK, Palette.MONO, AppStyle.SMOOTH, state, roomActions = actions) }
        rule.onNode(hasText("Connect") and isSelectable()).performClick()
    }

    @Test fun muteWorksHereAndOnOtherScreens() {
        rule.onNodeWithText("Tap to mute").performClick(); rule.onNodeWithText("Tap to talk").assertIsDisplayed()
        rule.onNode(hasText("Music") and isSelectable()).performClick()
        rule.onNodeWithText("You are muted").assertIsDisplayed(); rule.onNodeWithText("Unmute").performClick()
        rule.onNodeWithText("Microphone live").assertIsDisplayed(); assertFalse(state.muted)
    }

    @Test fun friendsShowWhyTheyAreQuietAndCanBeAdjusted() {
        for (t in listOf("Talking", "Muted", "On a phone call")) rule.onNodeWithText(t).assertExists()
        rule.onNodeWithText("Me").assertDoesNotExist()
        rule.onNodeWithText("Ana").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Volume of Ana").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }
        rule.onNodeWithText("Mute Ana").performScrollTo().performClick()
        assertEquals(FriendSound(12, true), state.friends["Ana"]); rule.onNodeWithText("Muted by you").assertExists(); save("room-friends")
    }

    @Test fun echoWarningOnlyOnLoudspeaker() {
        val warning = rule.onNodeWithText("friends may hear an echo", substring = true); warning.assertDoesNotExist()
        state = state.copy(output = "Loudspeaker"); warning.assertExists()
        state = state.copy(muted = true); warning.assertDoesNotExist()
    }

    @Test fun nearbyRoomsAndCodes() {
        state = ConnectState("Me", "Not connected")
        rule.onNodeWithText("Find rooms nearby").performScrollTo().performClick(); rule.onNodeWithText("Looking…", substring = true).assertExists()
        state = state.copy(nearby = listOf(NearbyRoom("k1", "Hana", "Bluetooth, strong signal")))
        rule.onNodeWithText("Hana").performScrollTo(); save("nearby"); rule.onNodeWithText("Hana").performClick()
        state = state.copy(pairing = Pairing("Hana", "123 456", false)); save("pairing"); rule.onNodeWithText("Same code").performClick()
        state = state.copy(pairing = null, requests = listOf(JoinRequest(7, "Gil", "123 456")))
        rule.onNodeWithText("Gil wants to join").assertIsDisplayed(); rule.onNodeWithText("Allow").performClick()
        assertEquals(listOf("k1", true, 7L to true), calls)
    }
}
