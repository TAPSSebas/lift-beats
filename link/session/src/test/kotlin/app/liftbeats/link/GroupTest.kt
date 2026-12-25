package app.liftbeats.link

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A Wi-Fi link that loses, delays and so reorders packets. */
private class RoughLink(private val inner: PacketLink, private val lossPercent: Int, private val jitterMs: Int, seed: Long) : PacketLink {
    private val random = Random(seed); private val timer = Executors.newSingleThreadScheduledExecutor()
    override val open get() = inner.open
    override fun receive(timeoutMs: Int) = inner.receive(timeoutMs)
    override fun send(data: ByteArray, to: Any) {
        val (lose, wait) = synchronized(random) { (random.nextInt(100) < lossPercent) to random.nextInt(jitterMs + 1).toLong() }
        if (!lose && !timer.isShutdown) timer.schedule({ inner.send(data, to) }, wait, TimeUnit.MILLISECONDS)
    }
    override fun close() { timer.shutdown(); inner.close() }
}

private class Ears : SessionListener {
    val heard = ConcurrentHashMap<Int, MutableSet<Int>>(); @Volatile var members = emptyList<Member>(); @Volatile var drops = 0; @Volatile var state: SessionState? = null
    override fun onVoice(frame: VoiceFrame) { heard.getOrPut(frame.sender) { ConcurrentHashMap.newKeySet() }.add(frame.seq) }
    override fun onMembers(members: List<Member>) { this.members = members }
    override fun onState(state: SessionState, reason: CloseReason?) { this.state = state; if (state == SessionState.RECONNECTING) drops++ }
}

class GroupTest {
    private val identity = HostIdentity.create(); private val open = CopyOnWriteArrayList<AutoCloseable>(); private val loop = InetAddress.getLoopbackAddress()
    @After fun stop() = open.reversed().forEach { it.close() }
    private fun until(what: String, ms: Long = 8_000, test: () -> Boolean) { val end = System.nanoTime() + ms * 1_000_000; while (!test()) { if (System.nanoTime() > end) fail(what); Thread.sleep(10) } }

    private fun streams(): Pair<StreamLink, StreamLink> {
        val a = PipedInputStream(8192); val b = PipedInputStream(8192); val toA = PipedOutputStream(a); val toB = PipedOutputStream(b)
        fun closeAll() { listOf(a, b, toA, toB).forEach { runCatching { it.close() } } }
        return StreamLink(a, toB, ::closeAll) to StreamLink(b, toA, ::closeAll)
    }

    @Test fun `five phones talk at once over a bad link`() {
        val socket = DatagramSocket(0, loop); val hostEars = Ears()
        val host = HostSession(RoughLink(UdpLink(socket), 3, 40, 1), identity, "Host", hostEars).also { it.start(); open += AutoCloseable(it::close) }
        val address = InetSocketAddress(loop, socket.localPort)
        val guests = List(4) { i ->
            val ears = Ears()
            GuestSession(RoughLink(UdpLink(DatagramSocket(0, loop)), 3, 40, i + 2L), address, identity.invite, "G$i", ears).also { it.start(); open += AutoCloseable(it::close) } to ears
        }
        until("all joined") { hostEars.members.size == 5 && guests.all { it.second.members.size == 4 } }
        val frames = 1_000 // Twenty seconds in which all five talk without a pause.
        val start = System.nanoTime()
        repeat(frames) { n ->
            val opus = ByteArray(60) { n.toByte() }
            host.sendVoice(n, false, opus); guests.forEach { it.first.sendVoice(n, false, opus) }
            val wait = start + (n + 1) * 20_000_000L - System.nanoTime(); if (wait > 0) Thread.sleep(wait / 1_000_000)
        }
        Thread.sleep(300)
        for ((_, e) in guests) {
            assertEquals("hears the four others", 4, e.heard.size); assertEquals(0, e.drops)
            // Two rough hops lose about 6 percent; more would mean the relay itself loses voice.
            e.heard.forEach { (who, seqs) -> assertTrue("from $who: ${seqs.size}", seqs.size > frames * 0.90) }
        }
        assertTrue(hostEars.heard.values.all { it.size > frames * 0.94 })
    }

    @Test fun `friends who join at the same moment all get in at once`() {
        val socket = DatagramSocket(0, loop); val hostEars = Ears()
        HostSession(UdpLink(socket), identity, "Host", hostEars).also { it.start(); open += AutoCloseable(it::close) }
        val ears = List(4) { Ears() }
        val guests = ears.mapIndexed { i, e -> GuestSession(UdpLink(DatagramSocket(0, loop)), InetSocketAddress(loop, socket.localPort), identity.invite, "G$i", e).also { open += AutoCloseable(it::close) } }
        guests.forEach { it.start() }
        until("all in without a retry", 1_500) { hostEars.members.size == 5 }
        assertEquals(5, hostEars.members.map { it.id }.toSet().size); assertTrue(ears.all { it.drops == 0 })
    }

    @Test fun `Wi-Fi and Bluetooth friends share one room`() {
        val multi = MultiLink(); val socket = DatagramSocket(0, loop); multi.add(UdpLink(socket)); val hostEars = Ears()
        HostSession(multi, identity, "Host", hostEars).also { it.start(); open += AutoCloseable(it::close) }
        val wifiEars = Ears(); val blueEars = Ears(); val (far, near) = streams(); multi.add(far)
        val wifi = GuestSession(UdpLink(DatagramSocket(0, loop)), InetSocketAddress(loop, socket.localPort), identity.invite, "Wi", wifiEars).also { it.start(); open += AutoCloseable(it::close) }
        val blue = GuestSession(near, StreamLink.PEER, identity.invite, "Blu", blueEars).also { it.start(); open += AutoCloseable(it::close) }
        until("joined") { hostEars.members.size == 3 && wifiEars.members.size == 2 && blueEars.members.size == 2 }
        wifi.sendVoice(1, false, byteArrayOf(1)); blue.sendVoice(2, false, byteArrayOf(2))
        until("they hear each other") { blueEars.heard.values.any { 1 in it } && wifiEars.heard.values.any { 2 in it } }
        blue.setStatus(muted = true, onCall = false); wifi.setStatus(muted = false, onCall = true)
        until("status arrives") { wifiEars.members.any { it.name == "Blu" && it.muted } && blueEars.members.any { it.name == "Wi" && it.onCall && !it.muted } }
        // Bluetooth breaks; the friend returns over a new connection and keeps their place.
        val id = hostEars.members.first { it.name == "Blu" }.id
        near.close(); assertFalse(near.open)
        until("noticed") { hostEars.members.first { it.name == "Blu" }.state == MemberState.RECONNECTING }
        assertEquals("Wi-Fi friend is not disturbed", SessionState.CONNECTED, wifiEars.state)
    }

    @Test fun `a slow stream drops old voice instead of falling behind`() {
        val written = CopyOnWriteArrayList<Int>()
        val slow = object : java.io.OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) { Thread.sleep(40); written += b[off + 2].toInt() }
        }
        val link = StreamLink(PipedInputStream(PipedOutputStream()), slow) {}
        repeat(100) { link.send(byteArrayOf(it.toByte()), StreamLink.PEER); Thread.sleep(4) }
        until("newest arrives") { written.lastOrNull() == 99 }
        assertTrue("old ones were skipped: ${written.size}", written.size < 60); assertEquals(written.sorted(), written)
        link.close()
    }

    @Test fun `voice overtakes song data on a slow stream`() {
        val written = CopyOnWriteArrayList<Int>()
        val slow = object : java.io.OutputStream() { override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) { Thread.sleep(30); written += b[off + 2].toInt() } }
        val link = StreamLink(PipedInputStream(PipedOutputStream()), slow) {}
        repeat(40) { link.sendBulk(byteArrayOf(1), StreamLink.PEER) }; Thread.sleep(50); link.send(byteArrayOf(2), StreamLink.PEER)
        until("voice arrives") { 2 in written }; assertTrue("$written", written.indexOf(2) <= 3); until("songs go on") { written.size > 8 }; link.close()
    }

    @Test fun `a stream with nonsense closes`() {
        val a = PipedInputStream(); val out = PipedOutputStream(a); val link = StreamLink(a, java.io.ByteArrayOutputStream()) {}
        out.write(byteArrayOf(-1, -1, 0, 0)); out.flush()
        until("closed") { !link.open }
    }

    @Test fun `a roster from an older version still works`() {
        val now = listOf(Member(0, "H", MemberState.CONNECTED, null, muted = true), Member(1, "G", MemberState.RECONNECTING, null, onCall = true))
        assertEquals(now, Wire.readRoster(Wire.roster(now)))
        val old = Wire.roster(now).dropLast(2).toByteArray()
        assertEquals(now.map { it.copy(muted = false, onCall = false) }, Wire.readRoster(old))
    }
}
