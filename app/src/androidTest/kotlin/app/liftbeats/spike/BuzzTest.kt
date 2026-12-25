package app.liftbeats.spike

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.*
import app.liftbeats.link.Member
import app.liftbeats.link.MemberState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Vibrations must confirm the few actions that need it, once each, and stay away from everything else. */
class BuzzTest {
    @get:Rule val rule = createComposeRule()
    private val felt = mutableListOf<Buzz>()
    private fun expect(vararg kinds: Buzz) { rule.waitForIdle(); assertEquals(kinds.toList(), felt.toList()); felt.clear() }
    private fun tab(name: String) = rule.onNode(hasText(name) and isSelectable()).performClick()

    @Test fun onlyTheRightActionsVibrate() {
        var room by mutableStateOf(ConnectState("Me", "Connected", active = true, members = listOf(Member(1, "Sam", MemberState.CONNECTED, 20))))
        rule.setContent {
            CompositionLocalProvider(LocalBuzz provides { felt += it }) { PretendApp(ThemeMode.DARK, Palette.VOLT, AppStyle.SMOOTH, room) }
        }
        expect() // Opening the app.
        rule.onNodeWithContentDescription("Next song").performClick(); expect(Buzz.TAP)
        rule.onNodeWithText("Albums").performClick(); tab("Settings"); expect()
        rule.onNodeWithText("Vibration").performScrollTo().performClick(); rule.waitForIdle(); assertEquals(1, felt.size); felt.clear()
        val slider = rule.onNodeWithContentDescription("Microphone volume").performScrollTo()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(7f) }; expect()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(30f) }; expect(Buzz.TICK)
        tab("Connect"); expect()
        val talk = rule.onNodeWithText("Hold to talk")
        talk.performTouchInput { down(center) }; expect(Buzz.TALK)
        talk.performTouchInput { up() }; expect(Buzz.TALK_END)
        room = room.copy(members = room.members + Member(2, "Alex", MemberState.CONNECTED, 20)); expect(Buzz.DONE)
        room = room.copy(members = room.members.take(1)); expect()
    }
}
