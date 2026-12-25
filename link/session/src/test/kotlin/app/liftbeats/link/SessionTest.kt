package app.liftbeats.link

import com.southernstorm.noise.protocol.HandshakeState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

private class Recorder : SessionListener {
    val states = CopyOnWriteArrayList<Pair<SessionState, CloseReason?>>()
    val voice = CopyOnWriteArrayList<VoiceFrame>()
    @Volatile var members = emptyList<Member>()
    override fun onState(state: SessionState, reason: CloseReason?) { states += state to reason }
    override fun onMembers(members: List<Member>) { this.members = members }
    override fun onVoice(frame: VoiceFrame) { voice += frame }
    val state get() = states.lastOrNull()?.first
}

/** Forwards datagrams between one guest and the host, so a test can cut the link or capture traffic. */
private class Proxy(private val target: InetSocketAddress) : AutoCloseable {
    private val front = DatagramSocket(0, InetAddress.getLoopbackAddress())
    private val back = DatagramSocket(0, InetAddress.getLoopbackAddress())
    @Volatile private var client: java.net.SocketAddress? = null
    @Volatile var cut = false
    @Volatile var duplicate = false
    val captured = CopyOnWriteArrayList<ByteArray>()
    val address = InetSocketAddress(InetAddress.getLoopbackAddress(), front.localPort)
    init {
        pump(front, back, { client = it }) { target }
        pump(back, front, {}) { client }
    }
    private fun pump(
        a: DatagramSocket, b: DatagramSocket, onFrom: (java.net.SocketAddress) -> Unit, to: () -> java.net.SocketAddress?,
    ) = thread(isDaemon = true) {
        val p = DatagramPacket(ByteArray(2000), 2000)
        try {
            while (true) {
                p.length = 2000
                a.receive(p)
                onFrom(p.socketAddress)
                val data = p.data.copyOf(p.length)
                captured += data
                val dest = to()
                if (!cut && dest != null) repeat(if (duplicate) 2 else 1) { b.send(DatagramPacket(data, data.size, dest)) }
            }
        } catch (_: java.io.IOException) {}
    }
    override fun close() { front.close(); back.close() }
}

class SessionTest {
    private val fast = Timing(heartbeatMs = 50, lostAfterMs = 250, giveUpAfterMs = 1_500, retryMinMs = 30, retryMaxMs = 100)
    private val open = mutableListOf<AutoCloseable>()
    private val identity = HostIdentity.create()

    @After fun tearDown() = open.reversed().forEach { it.close() }

    private fun until(what: String, ms: Long = 3_000, test: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!test()) { if (System.nanoTime() > end) fail("Timed out: $what"); Thread.sleep(5) }
    }

    private fun host(maxGuests: Int = 4): Triple<HostSession, Recorder, InetSocketAddress> {
        val r = Recorder(); val s = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val h = HostSession(UdpLink(s), identity, "Host", r, fast, maxGuests)
        h.start(); open += AutoCloseable { h.close() }
        return Triple(h, r, InetSocketAddress(InetAddress.getLoopbackAddress(), s.localPort))
    }

    private fun guest(name: String, to: InetSocketAddress, invite: Invite = identity.invite): Pair<GuestSession, Recorder> {
        val r = Recorder()
        val g = GuestSession(UdpLink(DatagramSocket(0, InetAddress.getLoopbackAddress())), to, invite, name, r, fast)
        g.start(); open += AutoCloseable { g.close() }
        return g to r
    }

    @Test fun `voice is relayed to everyone except the speaker`() {
        val (h, hr, addr) = host()
        val (a, ar) = guest("Ana", addr); val (_, br) = guest("Bo", addr)
        until("both joined") { hr.members.size == 3 && ar.members.size == 2 && br.members.size == 2 }
        a.sendVoice(7, false, byteArrayOf(1, 2, 3))
        until("host and Bo hear Ana") { hr.voice.size == 1 && br.voice.size == 1 }
        val anaId = hr.members.single { it.name == "Ana" }.id
        assertEquals(anaId, br.voice[0].sender); assertEquals(7, br.voice[0].seq)
        assertArrayEquals(byteArrayOf(1, 2, 3), br.voice[0].opus)
        h.sendVoice(1, true, byteArrayOf(9))
        until("guests hear host") { ar.voice.size == 1 && br.voice.size == 2 }
        assertTrue(ar.voice[0].last)
        until("round trip measured") { ar.members.any { it.rttMs != null } && hr.members.any { it.rttMs != null } }
    }

    @Test fun `reconnects after the link drops and keeps its place`() {
        val (_, hr, addr) = host(); val proxy = Proxy(addr).also { open += it }
        val (g, gr) = guest("Ana", proxy.address)
        until("joined") { hr.members.size == 2 && gr.state == SessionState.CONNECTED }
        val id = hr.members[1].id
        proxy.cut = true
        until("both notice") { gr.state == SessionState.RECONNECTING && hr.members.getOrNull(1)?.state == MemberState.RECONNECTING }
        proxy.cut = false
        until("back") { gr.state == SessionState.CONNECTED && hr.members.getOrNull(1)?.state == MemberState.CONNECTED }
        assertEquals(2, hr.members.size); assertEquals(id, hr.members[1].id)
        g.sendVoice(1, false, byteArrayOf(5)); until("voice works again") { hr.voice.size == 1 }
    }

    @Test fun `gives up when the host never answers`() {
        val dead = DatagramSocket(0, InetAddress.getLoopbackAddress()).also { open += it }
        val (_, gr) = guest("Ana", InetSocketAddress(InetAddress.getLoopbackAddress(), dead.localPort))
        until("timeout") { gr.states.lastOrNull() == SessionState.CLOSED to CloseReason.TIMED_OUT }
    }

    @Test fun `guest is told when the host leaves`() {
        val (h, _, addr) = host(); val (_, gr) = guest("Ana", addr)
        until("joined") { gr.state == SessionState.CONNECTED && gr.members.isNotEmpty() }
        h.close(); until("told") { gr.states.last() == SessionState.CLOSED to CloseReason.HOST_LEFT }
    }

    @Test fun `extra guest is refused`() {
        val (_, hr, addr) = host(maxGuests = 1); guest("Ana", addr)
        until("joined") { hr.members.size == 2 }
        val (_, br) = guest("Bo", addr)
        until("refused") { br.states.lastOrNull() == SessionState.CLOSED to CloseReason.FULL }
        assertEquals(2, hr.members.size)
    }

    @Test fun `wrong token or wrong host key cannot join`() {
        val (_, hr, addr) = host(); val good = identity.invite
        val badToken = Invite(good.networkName, good.passphrase, good.hostKey, ByteArray(16), good.port)
        val badKey = Invite(good.networkName, good.passphrase, HostIdentity.create().invite.hostKey, good.token, good.port)
        val a = guest("Mallory", addr, badToken).second; val b = guest("Trudy", addr, badKey).second
        until("both give up") { a.state == SessionState.CLOSED && b.state == SessionState.CLOSED }
        assertEquals(1, hr.members.size)
        assertFalse((a.states + b.states).any { it.first == SessionState.CONNECTED })
    }

    @Test fun `duplicated and replayed packets are heard once and audio is not sent in clear`() {
        val (_, hr, addr) = host(); val proxy = Proxy(addr).also { open += it }
        val (g, gr) = guest("Ana", proxy.address)
        until("joined") { gr.state == SessionState.CONNECTED && hr.members.size == 2 }
        proxy.duplicate = true
        val secret = "this must never be readable".toByteArray()
        repeat(20) { g.sendVoice(it, false, secret) }
        until("heard") { hr.voice.size >= 20 }; Thread.sleep(150)
        assertEquals((0 until 20).toList(), hr.voice.map { it.seq })
        assertTrue(proxy.captured.none { String(it, Charsets.ISO_8859_1).contains(String(secret)) })
    }

    @Test fun `replayed hello from a stranger does not add a member`() {
        val (_, hr, addr) = host(); val proxy = Proxy(addr).also { open += it }; guest("Ana", proxy.address)
        until("joined") { hr.members.size == 2 }
        val hello = proxy.captured.first { it[0] == Wire.HELLO }
        DatagramSocket(0, InetAddress.getLoopbackAddress()).use { it.send(DatagramPacket(hello, hello.size, addr)) }
        Thread.sleep(200)
        assertEquals(2, hr.members.size); assertEquals(MemberState.CONNECTED, hr.members[1].state)
    }

    @Test fun `channel accepts reordering but rejects replay tampering and very old packets`() {
        val (tx, rx) = channels()
        val w = SecureChannel.WINDOW; val p = List(w + 50) { tx.seal(Wire.DATA, byteArrayOf(it.toByte())) }
        assertNotNull(rx.open(p[5], p[5].size)); assertNotNull(rx.open(p[3], p[3].size))
        assertNull(rx.open(p[3], p[3].size)); assertNull(rx.open(p[5], p[5].size))
        val bad = p[6].copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNull(rx.open(bad, bad.size)); assertNotNull(rx.open(p[6], p[6].size))
        val last = w + 49; assertNotNull(rx.open(p[last], p[last].size)); assertNull(rx.open(p[7], p[7].size))
        assertNull("just too old", rx.open(p[49], p[49].size)); assertNotNull("just in time", rx.open(p[50], p[50].size)); assertNull(rx.open(p[50], p[50].size))
        assertNull(rx.open(byteArrayOf(3, 0), 2))
    }

    private fun channels(): Pair<SecureChannel, SecureChannel> {
        val i = newHandshake(HandshakeState.INITIATOR); val r = newHandshake(HandshakeState.RESPONDER)
        i.remotePublicKey.setPublicKey(identity.invite.hostKey, 0); r.localKeyPair.setPrivateKey(identity.privateKey, 0)
        i.start(); r.start()
        val buf = ByteArray(200); val out = ByteArray(200)
        var n = i.writeMessage(buf, 0, null, 0, 0); r.readMessage(buf, 0, n, out, 0)
        n = r.writeMessage(buf, 0, null, 0, 0); i.readMessage(buf, 0, n, out, 0)
        return SecureChannel(i.split()) to SecureChannel(r.split())
    }

    @Test fun `short invite survives a round trip and suits a small QR code`() {
        repeat(20) {
            val invite = HostIdentity.create().invite; val text = invite.encode(); val back = Invite.decode(text)!!
            assertEquals(invite.networkName, back.networkName); assertEquals(invite.passphrase, back.passphrase)
            assertArrayEquals(invite.hostKey, back.hostKey); assertArrayEquals(invite.token, back.token)
            assertTrue(back.isWifiDirect); assertTrue(text, text.length <= 90 && text.matches(Regex("[A-Z0-9]+")))
        }
    }

    @Test fun `invite rejects junk`() {
        val good = identity.invite.encode()
        for (bad in listOf("", "LB3", "https://example.com", "LB2:a:b:c:d:e:2", good.dropLast(4), good + "AAAA", good.dropLast(1) + "!", good.lowercase()))
            assertNull(bad, Invite.decode(bad))
    }

    @Test fun `different hosts get different networks`() =
        assertEquals(50, List(50) { HostIdentity.create().invite.networkName }.toSet().size)

    @Test fun `invite can carry a hotspot with an unusual name`() {
        val hotspot = identity.invite.onNetwork("Andr:oid Share é", "pass:word 12", wpa3 = true)
        val back = Invite.decode(hotspot.encode())!!
        assertEquals("Andr:oid Share é", back.networkName); assertEquals("pass:word 12", back.passphrase)
        assertTrue(back.wpa3); assertFalse(back.isWifiDirect); assertTrue(identity.invite.isWifiDirect)
        assertArrayEquals(identity.invite.token, back.token)
    }

    @Test fun `long names are trimmed without breaking characters`() {
        val b = Wire.nameBytes("🎵".repeat(30)); assertTrue(b.size <= Wire.MAX_NAME); assertFalse(String(b).contains('\uFFFD'))
    }
}
