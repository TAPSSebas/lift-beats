package app.liftbeats.workout

import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test

class LogTest {
    private fun Log.did(at: Long, vararg sets: Pair<Double, Int>, exercise: String = "bench"): Log {
        var l = start(Plan(1, "Push", listOf(PlanItem(exercise))), at)
        sets.forEach { (kg, reps) -> l = l.addSet(0, SetDone(kg, reps, at + 1)) }
        return l.finish(at + 100)
    }

    @Test fun `every exercise has its own id and name`() {
        assertEquals(Exercises.all.size, Exercises.all.distinctBy { it.id }.size); assertEquals(Exercises.all.size, Exercises.all.distinctBy { it.name }.size)
        Exercises.examples.flatMap { it.second }.forEach { i -> assertTrue(i.exercise, Exercises.all.any { it.id == i.exercise }) }
    }
    @Test fun `bench and incline dumbbell, from plan to history`() {
        val plan = Plan(7, "Chest", listOf(PlanItem("bench", 2, 8), PlanItem("incline-db", 3, 10)))
        var l = Log().savePlan(plan).start(plan, 1000)
        assertEquals("the plan's reps come first", SetDone(0.0, 8), l.suggest(0))
        l = l.addSet(0, SetDone(60.0, 8)).addSet(0, SetDone(62.5, 6)).addSet(1, SetDone(22.0, 10))
        assertEquals(62.5, l.suggest(0).kg, 0.0)
        l = l.changeSet(0, 1, SetDone(62.5, 7)).finish(9000)
        assertNull(l.active); val w = l.history.single(); assertEquals(3, w.sets); assertEquals(60 * 8 + 62.5 * 7 + 220, l.volume(w), 0.01)
        val next = l.start(plan, 20_000); assertEquals("next time starts with last time's first set", 60.0, next.suggest(0).kg, 0.0)
        assertEquals("and goes on with the second", next.addSet(0, SetDone(65.0, 8)).suggest(0).kg, 65.0, 0.0)
    }
    @Test fun `a workout cannot be started over another, and an empty one is not kept`() {
        val l = Log().start(null, 1); assertSame(l, l.start(null, 2)); assertTrue(l.addEntry("squat").finish(5).history.isEmpty())
    }
    @Test fun `records need something to beat, and equalling is not beating`() {
        var l = Log().did(1000, 60.0 to 8); assertEquals(0, l.recordCount(l.history[0]))
        l = l.did(2000, 60.0 to 8, 65.0 to 5, 65.0 to 5)
        val w = l.history[1]; assertEquals(emptyList<Record>(), l.broken(w, 0, 0)); assertEquals(listOf(Record.WEIGHT), l.broken(w, 0, 1)); assertEquals(emptyList<Record>(), l.broken(w, 0, 2))
        assertEquals("more reps is a new estimate", listOf(Record.ONE_REP), l.did(3000, 60.0 to 10).let { it.broken(it.history[2], 0, 0) })
        assertEquals(65.0, l.records("bench")[Record.WEIGHT]!!.value, 0.0); assertEquals(2000, l.records("bench")[Record.WEIGHT]!!.workout)
        assertEquals("deleting the workout gives the old record back", 60.0, l.deleteWorkout(2000).records("bench")[Record.WEIGHT]!!.value, 0.0)
    }
    @Test fun `bodyweight counts reps and planks count seconds`() {
        val l = Log().did(1000, 0.0 to 8, exercise = "pull-up").did(2000, 0.0 to 10, exercise = "pull-up").did(3000, 0.0 to 60, exercise = "plank")
        assertEquals(setOf(Record.REPS), l.records("pull-up").keys); assertEquals(listOf(Record.REPS), l.broken(l.history[1], 0, 0))
        assertEquals("60 s", l.show(l.history[2].entries[0].sets[0], Kind.TIME)); assertEquals(0.0, l.volume(l.history[2]), 0.0)
    }
    @Test fun `estimates stop above twelve reps`() { assertEquals(100.0, Log.oneRepMax(SetDone(100.0, 1))!!, 0.0); assertEquals(116.67, Log.oneRepMax(SetDone(100.0, 5))!!, 0.01); assertNull(Log.oneRepMax(SetDone(40.0, 20))) }
    @Test fun `pounds come back as they were typed`() {
        val l = Log(unit = WeightUnit.LB); for (lb in listOf(135.0, 47.5, 2.5, 315.0)) assertEquals("${Log.number(lb)} lb", l.show(lb * WeightUnit.LB.kg))
        assertEquals("1.25", Log.number(1.25)); assertEquals("60", Log.number(60.0)); assertEquals(22.5, Log.read("22,5")!!, 0.0); assertNull(Log.read("abc")); assertNull(Log.read("-5")); assertNull(Log.read("NaN"))
    }
    @Test fun `everything survives saving, also halfway through a workout`() {
        val (withOwn, e) = Log(unit = WeightUnit.LB, sharing = true).addExercise(" Sled push ", Muscle.LEGS, Kind.WEIGHT, 5)
        val plan = Plan(3, "Leg \"day\"\n", listOf(PlanItem("squat", 5, 5, 180), PlanItem(e.id)))
        val l = withOwn.savePlan(plan).did(1000, 100.0 to 5).start(plan, 9000).addSet(0, SetDone(61.23496995, 5, 9500)).addEntry("plank")
        assertEquals(l, LogFile.read(LogFile.write(l)))
    }
    @Test fun `a damaged file is refused, not read as empty`() { for (bad in listOf("", "{}", "[]", LogFile.write(Log().did(1, 1.0 to 1)).dropLast(20), """{"version":99}""")) assertThrows(JSONException::class.java) { LogFile.read(bad) } }
    @Test fun `search finds words in any order and by muscle`() {
        assertEquals("incline-db", Log().search("dumbbell incline press", null).first().id); assertTrue(Log().search("pull up", null).any { it.id == "pull-up" })
        assertTrue(Log().search("", Muscle.CHEST).all { it.muscle == Muscle.CHEST }); assertTrue(Log().search("xyz", null).isEmpty())
    }
}
