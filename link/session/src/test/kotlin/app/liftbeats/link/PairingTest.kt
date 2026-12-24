package app.liftbeats.link

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Links in memory. [tamper] may change, drop (null) or read what passes. */
private class Wires(val tamper: (ByteArray) -> ByteArray? = { it }) {
    private val queues = List(2) { LinkedBlockingQueue<Packet>() }
    fun end(i: Int) = object : PacketLink {
        override val open = true
        override fun receive(timeoutMs: Int) = queues[i].poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        override fun send(data: ByteArray, to: Any) { tamper(data.copyOf())?.let { queues[1 - i].add(Packet("peer", it)) } }
        override fun close() {}
    }
}

class PairingTest {
    private val identity = HostIdentity.create()
    private val requests = CopyOnWriteArrayList<List<JoinRequest>>()
    private var host: HostSession? = null
    @After fun stop() { host?.close() }

    private fun host(link: PacketLink) = HostSession(link, identity, "Hana", object : SessionListener {
        override fun onJoinRequests(requests: List<JoinRequest>) { this@PairingTest.requests += requests }
    }).also { host = it; it.start() }
    private fun request(): JoinRequest {
        val end = System.nanoTime() + 8_000_000_000
        while (System.nanoTime() < end) { requests.lastOrNull()?.firstOrNull()?.let { return it }; Thread.sleep(5) }
        throw AssertionError("no request")
    }

    @Test fun `same code on both phones, then the guest gets the invite`() {
        val seen = CopyOnWriteArrayList<ByteArray>()
        val wires = Wires { seen += it; it }
        val h = host(wires.end(0)); var shown = ""; var by = ""
        val guest = PairingGuest(wires.end(1), "peer", "Gil") { name, code -> by = name; shown = code; }
        var result: PairingResult? = null
        val t = thread { result = guest.run(5_000) }
        val r = request()
        assertEquals("Gil", r.name); assertEquals("Hana", by); assertEquals(shown, r.code); assertTrue(shown.matches(Regex("\\d{3} \\d{3}")))
        h.answer(r.id, true); Thread.sleep(200)
        assertTrue("waits for the guest's own check", t.isAlive)
        guest.confirm(); t.join(3_000)
        val invite = (result as PairingResult.Joined).invite
        assertArrayEquals(identity.invite.token, invite.token); assertArrayEquals(identity.invite.hostKey, invite.hostKey)
        assertTrue("answered requests disappear", requests.last().isEmpty())
        val secret = identity.invite.token.toList()
        assertTrue("the token is never sent readable", seen.none { p -> p.toList().windowed(secret.size).any { it == secret } || String(p, Charsets.ISO_8859_1).contains("LB3") })
    }

    @Test fun `lost packets are repeated`() {
        val random = java.util.Random(4)
        val wires = Wires { if (synchronized(random) { random.nextInt(100) } < 40) null else it }
        val h = host(wires.end(0))
        val guest = PairingGuest(wires.end(1), "peer", "Gil") { _, _ -> }.also { it.confirm() }
        var result: PairingResult? = null
        val t = thread { result = guest.run(20_000) }
        h.answer(request().id, true); t.join(20_000)
        assertTrue("$result", result is PairingResult.Joined)
    }

    @Test fun `refusal and silence are told apart`() {
        val wires = Wires(); val h = host(wires.end(0))
        var result: PairingResult? = null
        val t = thread { result = PairingGuest(wires.end(1), "peer", "Gil") { _, _ -> }.run(5_000) }
        h.answer(request().id, false); t.join(3_000)
        assertEquals(PairingResult.Refused, result)
        assertEquals(PairingResult.NoAnswer, PairingGuest(Wires().end(1), "peer", "Gil") { _, _ -> }.run(300))
    }

    @Test fun `someone in the middle makes the codes differ and learns nothing`() {
        val toHost = Wires(); val toGuest = Wires()
        val h = host(toHost.end(0)); var guestCode = ""
        // The attacker talks to both sides with keys of their own.
        val attacker = HostIdentity.create()
        val fake = HostSession(toGuest.end(0), attacker, "Hana", object : SessionListener {})
        fake.start()
        val evilCode = CopyOnWriteArrayList<String>()
        val evil = PairingGuest(toHost.end(1), "peer", "Gil") { _, c -> evilCode += c }
        val t1 = thread { evil.run(1_500) }
        val guest = PairingGuest(toGuest.end(1), "peer", "Gil") { _, c -> guestCode = c }
        val t2 = thread { guest.run(1_500) }
        val r = request(); val end = System.nanoTime() + 2_000_000_000; while (guestCode.isEmpty() && System.nanoTime() < end) Thread.sleep(5)
        assertNotEquals(guestCode, r.code)
        t1.join(); t2.join(); fake.close(); assertNotNull(h)
    }

    @Test fun `a changed key or nonce is refused by the host`() {
        val wires = Wires { p -> if (p[0] == Pairing.REVEAL) p.also { it[5] = (it[5] + 1).toByte() } else p }
        host(wires.end(0))
        assertEquals(PairingResult.NoAnswer, PairingGuest(wires.end(1), "peer", "Gil") { _, _ -> }.run(1_200))
        assertTrue(requests.all { it.isEmpty() })
    }

    @Test fun `an invite from another host is not accepted`() {
        val other = HostIdentity.create()
        val key = com.southernstorm.noise.protocol.Noise.createDH("25519").apply { generateKeyPair() }
        val pub = ByteArray(32).also { key.getPublicKey(it, 0) }; val priv = ByteArray(32).also { key.getPrivateKey(it, 0) }
        val sealed = Pairing.sealFor(pub, other.invite.encode())
        assertEquals(other.invite.encode(), Pairing.open(priv, sealed))
        assertNull(Pairing.open(HostIdentity.create().privateKey, sealed))
        assertNull(Pairing.open(priv, sealed.also { it[40] = (it[40] + 1).toByte() }))
    }

    @Test fun `room tags match for the invited only and change every hour`() {
        val now = 1_800_000_000_000L; val invite = identity.invite; val tag = RoomTag.of(invite, now)
        assertTrue(RoomTag.matches(tag, invite, now + 3_600_000)); assertFalse(RoomTag.matches(tag, invite, now + 9_000_000))
        assertFalse(RoomTag.matches(tag, HostIdentity.create().invite, now))
        assertFalse(tag.contentEquals(RoomTag.of(invite, now + 3_600_000)))
    }
}
