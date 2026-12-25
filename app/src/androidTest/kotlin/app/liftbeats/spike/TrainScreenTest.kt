package app.liftbeats.spike

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.liftbeats.connect.ConnectState
import app.liftbeats.design.*
import app.liftbeats.train.*
import app.liftbeats.workout.*
import org.junit.*
import org.junit.Assert.*

/** The whole workout, by tapping and typing as in the gym. */
class TrainScreenTest {
    @get:Rule val rule = createComposeRule()
    private var state by mutableStateOf(TrainState()); private var style by mutableStateOf(AppStyle.SMOOTH); private var palette by mutableStateOf(Palette.VOLT)
    private val actions = object : TrainActions {
        override fun change(how: (Log) -> Log) { state = state.copy(log = how(state.log)) }
        override fun rest(seconds: Int) { state = state.copy(restUntil = System.currentTimeMillis() + seconds * 1000L, restSec = seconds) }
        override fun skipRest() { state = state.copy(restUntil = null) }
        override fun export() = Unit; override fun import() = Unit; override fun useOpened(yes: Boolean) = Unit
    }
    private fun save(name: String) { rule.waitForIdle(); rule.onRoot().captureToImage().asAndroidBitmap().saveAs(name) }
    private fun tap(text: String) = rule.onAllNodesWithText(text).onLast().let { n -> try { n.performScrollTo() } catch (_: AssertionError) {} // Pop-ups do not scroll.
        n.performClick() }
    private fun find(text: String) { rule.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasText(text)) }
    private fun type(box: String, text: String) { rule.onNode(hasContentDescription(box) and hasSetTextAction()).performScrollTo().performTextReplacement(text) }
    private fun open() {
        rule.setContent { PretendApp(ThemeMode.DARK, palette, style, ConnectState("Me", "Not connected"), train = state, training = actions) }
        rule.onNode(hasText("Train") and isSelectable()).performClick()
    }

    @Test fun makeAWorkoutThenDoIt() {
        rule.mainClock.autoAdvance = true; open(); save("train-1")
        find("New workout"); tap("New workout"); rule.onNode(hasText("Name") and hasSetTextAction()).performTextReplacement("Chest"); find("Add exercises"); tap("Add exercises")
        rule.onNode(hasText("Search") and hasSetTextAction()).performTextReplacement("bench press"); rule.onNode(hasText("Bench press") and hasClickAction()).performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("incline dumbbell"); rule.onNodeWithText("Incline dumbbell press").performClick(); save("train-2"); tap("Done")
        assertEquals(listOf("bench", "incline-db"), state.log.plans.single().items.map { it.exercise }); assertEquals("Chest", state.log.plans.single().name)
        save("train-3"); tap("Start workout")
        type("Weight, kg", "62,5"); type("Reps", "8"); tap("Save set")
        assertEquals(62.5, state.log.active!!.entries[0].sets.single().kg, 0.0); assertEquals(8, state.log.active!!.entries[0].sets.single().reps)
        rule.onNodeWithText("Set 2 of 3").assertExists(); rule.onNodeWithText("Rest").assertExists(); save("train-4")
        rule.onNodeWithContentDescription("Weight, kg up").performScrollTo().performClick(); tap("Save set"); tap("Save set")
        assertEquals(listOf(62.5, 65.0, 65.0), state.log.active!!.entries[0].sets.map { it.kg })
        rule.onNodeWithText("Set 1 of 3").assertExists(); type("Weight, kg", "24"); type("Reps", "10"); tap("Save set")
        // A typed number stays when the rest is over.
        type("Reps", "9"); rule.runOnIdle { actions.skipRest() }; rule.onNode(hasContentDescription("Reps") and hasSetTextAction()).assertTextContains("9"); tap("Save set")
        rule.onNode(hasText("Music") and isSelectable()).performClick(); rule.onNode(hasText("Chest") and hasClickAction()).performClick() // The strip leads back.
        find("Finish workout"); tap("Finish workout"); tap("Finish")
        rule.onNodeWithText("Total weight moved").assertExists(); save("train-5"); assertNull(state.log.active); assertEquals(5, state.log.history.single().sets)
    }

    @Test fun recordsHistoryAndLeaderboard() {
        val day = 86_400_000L; val today = System.currentTimeMillis(); var l = Log()
        val push = Plan(1, "Push", listOf(PlanItem("bench", 2, 8), PlanItem("overhead-press", 2, 8))); val legs = Plan(2, "Legs", listOf(PlanItem("squat", 2, 5), PlanItem("plank", 1, 60)))
        l = l.savePlan(push).savePlan(legs)
        for (i in 0..8) { val at = today - (9 - i) * 4 * day; val kg = listOf(60.0, 62.5, 62.5, 65.0, 65.0, 67.5, 65.0, 70.0, 72.5)[i]
            l = l.start(push, at).addSet(0, SetDone(kg, 8)).addSet(0, SetDone(kg + 2.5, 5)).addSet(1, SetDone(40.0 + i, 8)).finish(at + 3_100_000)
            l = l.start(legs, at + day).addSet(0, SetDone(90.0 + 2.5 * i, 5)).addSet(1, SetDone(0.0, 60 + 5 * i)).finish(at + day + 2_400_000) }
        state = TrainState(l, inRoom = true, board = listOf(Score("Ben", 3, 14_200, 105, 140, 170), Score("Cem", 2, 8_900, 80, 110, 0)), me = l.score("Anna", 0)); open(); save("train-6")
        find("Leaderboard"); tap("Leaderboard"); rule.onNodeWithText("Anna (you)").assertDoesNotExist(); assertFalse("off until asked for", state.log.sharing)
        tap("Share my numbers"); assertTrue(state.log.sharing); rule.onNodeWithText("Share my numbers").assertDoesNotExist(); tap("Bench"); rule.onNodeWithText("Anna (you)").assertExists(); save("train-7"); rule.onNodeWithContentDescription("Back").performClick()
        find("Records"); rule.onNodeWithText("Your best lifts and progress").performClick(); save("train-8"); tap("Bench press"); rule.onNodeWithText("Heaviest weight").assertExists(); save("train-9")
        style = AppStyle.TERMINAL; palette = Palette.SUNSET; save("train-10"); rule.onNodeWithContentDescription("Back").performClick(); rule.onNodeWithContentDescription("Back").performClick()
        style = AppStyle.SMOOTH; find("History"); tap("History"); save("train-11"); rule.onAllNodesWithText("Push")[0].performClick(); rule.onNodeWithText("Total weight moved").assertExists()
        rule.onNodeWithContentDescription("Workout options").performClick(); tap("Delete from history"); tap("Delete"); assertEquals(17, state.log.history.size); rule.onNodeWithContentDescription("History").assertExists()
    }
}
