package app.liftbeats.spike

import androidx.test.platform.app.InstrumentationRegistry
import app.liftbeats.workout.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class TrainerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "trainer-test/training.json")
    private fun main(go: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(go)
    private fun until(ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000 /* Android never fires an alarm sooner than after 5 s. */; while (!ok()) { assertTrue("took too long", System.currentTimeMillis() < end); Thread.sleep(20) } }
    @Before @After fun clean() { file.parentFile!!.deleteRecursively(); file.parentFile!!.mkdirs() }

    @Test fun everySetIsOnDiskAtOnce() {
        lateinit var t: Trainer
        main { t = Trainer(context, file); t.change { it.start(Plan(1, "Push", listOf(PlanItem("bench"))), 1000) }; repeat(20) { n -> t.change { it.addSet(0, SetDone(60.0 + n, 8)) } } }
        until { file.exists() && runCatching { LogFile.read(file.readText()).active!!.sets == 20 }.getOrDefault(false) }
        main { assertEquals("as if the app was stopped here", t.state.value.log, Trainer(context, file).state.value.log) }
    }
    @Test fun aDamagedFileIsKept() {
        file.writeText("{\"version\":1,\"plans\":[")
        main { val t = Trainer(context, file); assertNotNull(t.state.value.problem); t.change { it.savePlan(Plan(1, "New")) } }
        until { runCatching { LogFile.read(file.readText()).plans.size == 1 }.getOrDefault(false) }
        assertEquals("{\"version\":1,\"plans\":[", file.parentFile!!.listFiles()!!.single { it.name.startsWith("training-damaged") }.readText())
    }
    @Test fun restEnds() {
        lateinit var t: Trainer; main { t = Trainer(context, file); t.rest(1) }
        assertNotNull(t.state.value.restUntil); until { t.state.value.restUntil == null }
    }
}
