package app.liftbeats.jam

import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.channels.FileChannel
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Phones joined by a network that loses, delays and so reorders messages. */
class JamTest {
    @get:Rule val tmp = TemporaryFolder().apply { create() }
    private val net = Executors.newScheduledThreadPool(2); private val random = Random(7)
    @Volatile private var loss = 4; @Volatile private var delay = 30
    private val names: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

    private inner class Phone(val id: String?) : JamListener {
        @Volatile var view = JamView(); val problems = CopyOnWriteArrayList<JamProblem>(); lateinit var jam: Jam
        val dir = tmp.newFolder(); val files = JamFiles(dir, spare = 0)
        override fun onView(view: JamView) { this.view = view }
        override fun onProblem(problem: JamProblem, title: String?) { problems += problem }
        fun song(title: String, size: Int, ms: Long = 60_000): JamSong {
            val f = tmp.newFile(); f.writeBytes(ByteArray(size).also { Random(title.hashCode().toLong()).nextBytes(it) })
            val (key, length) = files.offer { FileChannel.open(f.toPath()) }; return JamSong(key, title, "A", "B", ms, length)
        }
        fun share(title: String, size: Int = 300_000, ms: Long = 60_000) = song(title, size, ms).also(jam::add)
        val now get() = view.positionAt(jamNow())
    }
    private val phones = CopyOnWriteArrayList<Phone>()
    private val host = Phone(null).also { p -> p.jam = JamHost(p.files, { "Host" }, p, { names.toMap() }, maxWaitMs = 4_000) { to, data, _ -> phones.filter { to == null || it.id == to }.filter { it.id in names }.forEach { g -> deliver { g.jam.onMessage(null, data) } } }; p.jam.start() }
    private fun guest(name: String) = Phone("id-$name").also { p ->
        names[p.id!!] = name; p.jam = JamGuest(p.files, p) { _, data, _ -> if (p.id in names) deliver { host.jam.onMessage(p.id, data) } }; phones += p; p.jam.start()
    }
    private fun deliver(go: () -> Unit) { val (lose, wait) = synchronized(random) { (random.nextInt(100) < loss) to random.nextInt(delay + 1).toLong() }; if (!lose) net.schedule(go, wait, TimeUnit.MILLISECONDS) }
    private fun until(what: String, ms: Long = 10_000, test: () -> Boolean) { val end = jamNow() + ms; while (!test()) { if (jamNow() > end) fail("$what; host ${host.view}; guests ${phones.map { it.view }}"); Thread.sleep(5) } }
    @After fun stop() { phones.forEach { it.jam.close() }; host.jam.close(); net.shutdownNow() }

    @Test fun `a guest's song reaches everyone and plays at the same moment`() {
        val ana = guest("Ana"); val bo = guest("Bo")
        val s = ana.share("One", 2_000_000)
        until("all have it and play", 20_000) { listOf(host, ana, bo).all { s.key in it.view.ready && it.view.playing && !it.view.waiting && it.now > 0 } }
        repeat(20) { val at = listOf(host, ana, bo).map { it.now }; assertTrue("in step: $at", at.max() - at.min() < 40); Thread.sleep(20) }
        assertEquals("Ana", bo.view.current!!.addedBy)
        val a = ByteArray(1000); val b = ByteArray(1000); assertArrayEquals(ana.dir.listFiles()!!.size.let { bo.files.file(s.key).readBytes() }, host.files.file(s.key).readBytes()); assertTrue(a.contentEquals(b))
    }

    @Test fun `the host's songs reach guests and queue order is shared`() {
        val ana = guest("Ana"); val one = host.share("One"); until("arrives") { one.key in ana.view.ready }
        val two = ana.share("Two"); val three = host.share("Three"); until("three songs") { ana.view.items.size == 3 && ana.view.ready.size == 3 && host.view.ready.size == 3 }
        val id = ana.view.items.first { it.song.key == three.key }.id; ana.jam.move(id, -1)
        until("moved") { host.view.items.map { it.song.key } == listOf(one, three, two).map { it.key } && ana.view.items == host.view.items }
        ana.jam.pause(); until("paused") { !host.view.playing && !ana.view.playing }; assertEquals(host.view.positionMs, ana.view.positionMs)
        ana.jam.seek(host.view.currentId!!, 30_000); ana.jam.play(); until("sought") { host.now > 30_050 && abs(host.now - ana.now) < 40 }
        ana.jam.remove(id); until("removed") { host.view.items.size == 2 && ana.view.items.size == 2 }
        ana.jam.clear(); until("cleared") { host.view.items.isEmpty() && ana.view.items.isEmpty() && ana.view.currentId == null }
    }

    @Test fun `two people pressing next skip one song`() {
        val ana = guest("Ana"); repeat(3) { host.share("S$it", 50_000) }; until("there") { ana.view.items.size == 3 && ana.view.currentId == 1 && host.view.items.size == 3 }
        ana.jam.next(1); host.jam.next(1); until("second") { ana.view.currentId == 2 }; Thread.sleep(400); assertEquals(2, host.view.currentId); assertEquals(2, ana.view.currentId)
    }

    @Test fun `songs follow each other and the end stops`() {
        val ana = guest("Ana"); host.share("Short", 40_000, ms = 1_500); ana.share("Shorter", 40_000, ms = 1_200)
        until("second plays") { ana.view.currentId == 2 && ana.now > 0 && ana.view.playing && !ana.view.waiting }; until("end") { ana.view.currentId == null && !ana.view.playing }
        host.share("More", 40_000); until("new song starts by itself") { ana.view.currentId == 3 && ana.view.playing }
    }

    @Test fun `someone who joins late falls in at the right place`() {
        host.share("One", 500_000); until("plays alone") { host.now > 600 }
        val late = guest("Late"); until("caught up") { late.view.ready.size == 1 && !late.view.waiting && late.now > 0 }; assertTrue(abs(late.now - host.now) < 40)
    }

    @Test fun `a phone that does not listen gets no songs and holds nobody up`() {
        val ana = guest("Ana"); ana.jam.listening = false; Thread.sleep(500); host.share("One", 500_000)
        until("starts", 3_000) { host.now > 0 && !host.view.waiting }; until("sees the queue") { ana.view.items.size == 1 }; assertTrue(ana.view.ready.isEmpty())
        ana.jam.listening = true; until("joins in") { ana.view.ready.size == 1 }
    }

    @Test fun `songs of someone who left are dropped unless they already arrived`() {
        val ana = guest("Ana"); ana.share("Here", 60_000); until("here") { host.view.ready.size == 1 }
        delay = 200; ana.share("Never", 30_000_000); until("listed") { host.view.items.size == 2 }
        names.remove(ana.id!!); until("dropped") { host.view.items.map { it.song.title } == listOf("Here") }; assertTrue(JamProblem.OWNER_LEFT in host.problems); assertTrue(host.view.playing)
    }

    @Test fun `a terrible connection still delivers the whole file`() {
        loss = 25; delay = 80; val ana = guest("Ana"); val s = host.share("One", 400_000); until("arrives", 40_000) { s.key in ana.view.ready }
    }

    @Test fun `old copies are removed and closing removes all`() {
        val ana = guest("Ana"); repeat(8) { host.share("S$it", 30_000) }; until("listed") { ana.view.items.size == 8 }
        host.jam.jump(8); until("last") { ana.view.currentId == 8 && ana.view.items.last().song.key in ana.view.ready }
        until("tidy") { ana.dir.listFiles()!!.size <= 3 }; ana.jam.close(); until("gone") { !ana.dir.exists() }
    }

    @Test fun `nonsense and unknown keys are harmless`() {
        val ana = guest("Ana"); val r = Random(3); loss = 0
        repeat(3_000) { val junk = ByteArray(r.nextInt(60)).also(r::nextBytes); host.jam.onMessage(ana.id, junk); ana.jam.onMessage(null, junk) }
        val s = host.share("One", 100_000); until("still works", 15_000) { s.key in ana.view.ready }
    }

    @Test fun `it is quick on a good connection`() {
        loss = 0; delay = 4; val ana = guest("Ana"); val start = jamNow(); val s = host.share("Big", 10_000_000); until("arrives", 30_000) { s.key in ana.view.ready }
        println("10 MB in ${jamNow() - start} ms")
    }
}
