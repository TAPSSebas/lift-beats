package app.liftbeats.link

import com.southernstorm.noise.protocol.HandshakeState
import java.security.GeneralSecurityException
import java.security.MessageDigest

/** Runs on the hosting phone: admits friends and relays every voice frame to the others. */
class HostSession(
    link: PacketLink,
    private val identity: HostIdentity,
    private val name: String,
    listener: SessionListener,
    private val timing: Timing = Timing(),
    private val maxGuests: Int = 4,
) : LinkSession(link, listener) {

    private class Guest(
        val address: Any,
        val guestId: String,
        val name: String,
        val channel: SecureChannel,
        val hello: ByteArray,
        val welcome: ByteArray,
        var id: Int,
        var lastHeard: Long,
    ) {
        var state = MemberState.CONNECTED
        var rttMs: Int? = null
        var muted = false
        var onCall = false
    }

    private val lock = Any()
    private val pending = LinkedHashMap<Any, Guest>()
    private val guests = LinkedHashMap<Any, Guest>()
    private var nextBeat = 0L
    @Volatile private var muted = false
    @Volatile private var onCall = false
    /** The invite for people who join through a code comparison. Set it to the network that really came up. */
    @Volatile var currentInvite: Invite = identity.invite
    /** Whether people without an invite may ask to join. */
    @Volatile var welcomesStrangers = true
    private val desk = PairingDesk(identity.invite.hostKey, name, { currentInvite.encode() }, ::transmit, listener::onJoinRequests)

    fun answer(request: Long, allow: Boolean) = desk.answer(request, allow, nowMs())

    override fun setStatus(muted: Boolean, onCall: Boolean) {
        this.muted = muted
        this.onCall = onCall
        if (running) publishMembers()
    }

    override fun start() {
        super.start()
        listener.onState(SessionState.CONNECTED, null)
        publishMembers()
    }

    override fun sendVoice(seq: Int, last: Boolean, opus: ByteArray) {
        val plain = Wire.audio(VoiceFrame(HOST_ID, seq, last, opus))
        broadcast(plain, except = null)
    }

    override fun sendApp(data: ByteArray, to: String?, bulk: Boolean) {
        val targets = synchronized(lock) { guests.values.filter { to == null || it.guestId == to } }
        val plain = byteArrayOf(Wire.APP) + data
        targets.forEach { transmit(it.channel.seal(Wire.DATA, plain), it.address, bulk) }
    }

    /** The guests in the room: their lasting id and their name. */
    fun guestNames(): Map<String, String> = synchronized(lock) { guests.values.associate { it.guestId to it.name } }

    override fun close() {
        if (!running) return
        repeat(3) { broadcast(byteArrayOf(Wire.BYE), except = null) }
        stopWorker()
        listener.onState(SessionState.CLOSED, CloseReason.LOCAL)
    }

    override fun onPacket(data: ByteArray, length: Int, from: Any) {
        when (data[0]) {
            Wire.HELLO -> onHello(data.copyOf(length), from)
            Wire.DATA -> onData(data, length, from)
            Pairing.ASK, Pairing.REVEAL -> if (welcomesStrangers) desk.onPacket(data, from, nowMs())
        }
    }

    private fun onHello(hello: ByteArray, from: Any) {
        synchronized(lock) {
            // Our reply was lost: repeat it rather than starting a second handshake.
            (pending[from] ?: guests[from])?.takeIf { it.hello.contentEquals(hello) }?.let {
                transmit(it.welcome, from)
                return
            }
        }
        val hs = newHandshake(HandshakeState.RESPONDER)
        try {
            hs.localKeyPair.setPrivateKey(identity.privateKey, 0)
            hs.start()
            val payload = ByteArray(hello.size)
            val n = hs.readMessage(hello, 1, hello.size - 1, payload, 0)
            val fixed = Invite.TOKEN_SIZE + Wire.GUEST_ID_SIZE
            if (n <= fixed || n > fixed + Wire.MAX_NAME) return
            if (!MessageDigest.isEqual(payload.copyOf(Invite.TOKEN_SIZE), identity.invite.token)) return
            val guestId = payload.copyOfRange(Invite.TOKEN_SIZE, fixed).joinToString("") { "%02x".format(it) }
            val guestName = String(payload, fixed, n - fixed)

            synchronized(lock) {
                val existing = guests.values.firstOrNull { it.guestId == guestId } ?: pending.values.firstOrNull { it.guestId == guestId }
                val free = (1..maxGuests).filter { c -> guests.values.none { it.id == c } }
                // Friends who join at the same moment must not be offered the same place.
                val id = existing?.id ?: free.firstOrNull { c -> pending.values.none { it.id == c } } ?: free.firstOrNull() ?: FULL
                val reply = ByteArray(128)
                reply[0] = Wire.WELCOME
                val size = 1 + hs.writeMessage(reply, 1, byteArrayOf(id.toByte()), 0, 1)
                val welcome = reply.copyOf(size)
                if (id != FULL) {
                    // Not trusted yet: a replayed HELLO gets this far but can never send valid DATA.
                    if (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
                    pending[from] =
                        Guest(from, guestId, guestName, SecureChannel(hs.split()), hello, welcome, id, nowMs())
                }
                transmit(welcome, from)
            }
        } catch (_: GeneralSecurityException) {
            // Wrong key or damaged packet. Say nothing to strangers.
        } finally {
            hs.destroy()
        }
    }

    private fun onData(data: ByteArray, length: Int, from: Any) {
        var changed = false
        var plain: ByteArray? = null
        val guest = synchronized(lock) {
            val waiting = pending[from]
            plain = waiting?.channel?.open(data, length)
            if (waiting != null && plain != null) {
                pending.remove(from)
                guests.values.removeAll { it.guestId == waiting.guestId }
                if (guests.size >= maxGuests) return
                if (guests.values.any { it.id == waiting.id }) {
                    // Someone else took this place meanwhile; dropping it makes the guest retry.
                    return
                }
                guests[from] = waiting
                changed = true
                waiting
            } else {
                guests[from]?.also { plain = it.channel.open(data, length) }
            }
        } ?: return
        val p = plain ?: return
        if (p.isEmpty()) return
        synchronized(lock) {
            guest.lastHeard = nowMs()
            if (guest.state != MemberState.CONNECTED) { guest.state = MemberState.CONNECTED; changed = true }
        }
        when (p[0]) {
            Wire.AUDIO -> Wire.readAudio(p)?.let {
                // The host assigns the sender, so nobody can speak as someone else.
                val frame = VoiceFrame(guest.id, it.seq, it.last, it.opus)
                listener.onVoice(frame)
                broadcast(Wire.audio(frame), except = guest)
            }
            Wire.APP -> listener.onApp(guest.guestId, p.copyOfRange(1, p.size))
            Wire.PING -> Wire.readTime(p)?.let { send(guest, Wire.time(Wire.PONG, it)) }
            Wire.PONG -> Wire.readTime(p)?.let { guest.rttMs = ((System.nanoTime() - it) / 1_000_000).toInt() }
            Wire.STATUS -> if (p.size >= 2) {
                val m = p[1].toInt() and 1 != 0
                val c = p[1].toInt() and 2 != 0
                if (guest.muted != m || guest.onCall != c) { guest.muted = m; guest.onCall = c; changed = true }
            }
            Wire.BYE -> { synchronized(lock) { guests.remove(from) }; changed = true }
        }
        if (changed) publishMembers()
    }

    override fun onTick(now: Long) {
        desk.onTick(now)
        if (now < nextBeat) return
        nextBeat = now + timing.heartbeatMs
        synchronized(lock) {
            guests.values.removeAll { now - it.lastHeard > timing.giveUpAfterMs }
            pending.values.removeAll { now - it.lastHeard > timing.lostAfterMs }
            guests.values.forEach { if (now - it.lastHeard > timing.lostAfterMs) it.state = MemberState.RECONNECTING }
        }
        broadcast(Wire.time(Wire.PING, System.nanoTime()), except = null)
        publishMembers()
    }

    private fun publishMembers() {
        val members = synchronized(lock) {
            listOf(Member(HOST_ID, name, MemberState.CONNECTED, null, muted, onCall)) +
                guests.values.map { Member(it.id, it.name, it.state, it.rttMs, it.muted, it.onCall) }
        }
        listener.onMembers(members)
        // Repeated every heartbeat, so a lost roster packet corrects itself.
        broadcast(Wire.roster(members), except = null)
    }

    private fun send(g: Guest, plain: ByteArray) = transmit(g.channel.seal(Wire.DATA, plain), g.address)

    private fun broadcast(plain: ByteArray, except: Guest?) {
        val targets = synchronized(lock) { guests.values.filter { it !== except } }
        targets.forEach { send(it, plain) }
    }

    companion object {
        const val HOST_ID = 0
        internal const val FULL = 255
        private const val MAX_PENDING = 16
    }
}
