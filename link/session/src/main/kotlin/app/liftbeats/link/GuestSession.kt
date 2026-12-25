package app.liftbeats.link

import com.southernstorm.noise.protocol.HandshakeState
import java.security.GeneralSecurityException
import java.security.SecureRandom

/** Runs on a friend's phone. Reconnects by itself after a drop until [Timing.giveUpAfterMs]. */
class GuestSession(
    link: PacketLink,
    private val host: Any,
    private val invite: Invite,
    private val name: String,
    listener: SessionListener,
    private val timing: Timing = Timing(),
    /** Keep this stable across sessions so the host recognises a returning friend. */
    private val guestId: ByteArray = newGuestId(),
) : LinkSession(link, listener) {

    init { require(guestId.size == Wire.GUEST_ID_SIZE) }

    private var handshake: HandshakeState? = null
    private var hello = ByteArray(0)
    private var state = SessionState.CONNECTING
    private var myId = -1
    private var rttMs: Int? = null
    private var searchingSince = 0L
    private var lastHeard = 0L
    private var nextSend = 0L
    private var retryMs = timing.retryMinMs
    @Volatile private var channel: SecureChannel? = null
    @Volatile private var status = Wire.flags(muted = false, onCall = false)

    override fun start() {
        searchingSince = nowMs()
        listener.onState(SessionState.CONNECTING, null)
        super.start()
    }

    override fun sendVoice(seq: Int, last: Boolean, opus: ByteArray) {
        send(Wire.audio(VoiceFrame(0, seq, last, opus)))
    }

    override fun setStatus(muted: Boolean, onCall: Boolean) { status = Wire.flags(muted, onCall); sendStatus() }
    private fun sendStatus() = send(byteArrayOf(Wire.STATUS, status.toByte()))

    override fun sendApp(data: ByteArray, to: String?, bulk: Boolean) {
        channel?.let { transmit(it.seal(Wire.DATA, byteArrayOf(Wire.APP) + data), host, bulk) }
    }

    override fun close() {
        if (!running) return
        repeat(3) { send(byteArrayOf(Wire.BYE)) }
        finish(CloseReason.LOCAL)
    }

    override fun onPacket(data: ByteArray, length: Int, from: Any) {
        if (from != host) return
        when (data[0]) {
            Wire.WELCOME -> onWelcome(data, length)
            Wire.DATA -> channel?.open(data, length)?.takeIf { it.isNotEmpty() }?.let(::onPlain)
        }
    }

    private fun onWelcome(data: ByteArray, length: Int) {
        val hs = handshake ?: return
        val payload = ByteArray(length)
        val n = try {
            hs.readMessage(data, 1, length - 1, payload, 0)
        } catch (_: GeneralSecurityException) {
            // Forged or stale. The library poisons a failed handshake, so begin a new one.
            dropHandshake()
            return
        }
        if (n != 1) { dropHandshake(); return }
        val id = payload[0].toInt() and 0xff
        if (id == HostSession.FULL) { finish(CloseReason.FULL); return }
        channel = SecureChannel(hs.split())
        dropHandshake()
        myId = id
        lastHeard = nowMs()
        retryMs = timing.retryMinMs
        send(Wire.time(Wire.PING, System.nanoTime())) // Proves to the host that we are real.
        nextSend = nowMs() + timing.heartbeatMs
        setState(SessionState.CONNECTED)
    }

    private fun onPlain(p: ByteArray) {
        lastHeard = nowMs()
        when (p[0]) {
            Wire.AUDIO -> Wire.readAudio(p)?.let(listener::onVoice)
            Wire.APP -> listener.onApp(null, p.copyOfRange(1, p.size))
            Wire.PING -> Wire.readTime(p)?.let { send(Wire.time(Wire.PONG, it)) }
            Wire.PONG -> Wire.readTime(p)?.let { rttMs = ((System.nanoTime() - it) / 1_000_000).toInt() }
            Wire.ROSTER -> Wire.readRoster(p)?.let { list ->
                listener.onMembers(
                    list.filter { it.id != myId }
                        .map { if (it.id == HostSession.HOST_ID) it.copy(rttMs = rttMs) else it },
                )
            }
            Wire.BYE -> finish(CloseReason.HOST_LEFT)
        }
    }

    override fun onTick(now: Long) {
        if (state == SessionState.CONNECTED && now - lastHeard > timing.lostAfterMs) {
            channel = null
            searchingSince = now
            nextSend = now
            rttMs = null
            setState(SessionState.RECONNECTING)
        }
        if (state != SessionState.CONNECTED && now - searchingSince > timing.giveUpAfterMs) {
            finish(CloseReason.TIMED_OUT)
            return
        }
        if (now < nextSend) return
        if (state == SessionState.CONNECTED) {
            send(Wire.time(Wire.PING, System.nanoTime()))
            sendStatus() // Repeated, so a lost one corrects itself.
            nextSend = now + timing.heartbeatMs
        } else {
            if (handshake == null) beginHandshake()
            transmit(hello, host)
            nextSend = now + retryMs
            retryMs = (retryMs * 3 / 2).coerceAtMost(timing.retryMaxMs)
        }
    }

    private fun beginHandshake() {
        val hs = newHandshake(HandshakeState.INITIATOR)
        hs.remotePublicKey.setPublicKey(invite.hostKey, 0)
        hs.start()
        val payload = invite.token + guestId + Wire.nameBytes(name)
        val out = ByteArray(256)
        out[0] = Wire.HELLO
        hello = out.copyOf(1 + hs.writeMessage(out, 1, payload, 0, payload.size))
        handshake = hs
    }

    private fun dropHandshake() { handshake?.destroy(); handshake = null }

    private fun send(plain: ByteArray) { channel?.let { transmit(it.seal(Wire.DATA, plain), host) } }

    private fun setState(s: SessionState) { state = s; listener.onState(s, null) }

    private fun finish(reason: CloseReason) {
        if (!running) return
        stopWorker()
        state = SessionState.CLOSED
        listener.onState(SessionState.CLOSED, reason)
    }

    companion object {
        fun newGuestId() = ByteArray(Wire.GUEST_ID_SIZE).also { SecureRandom().nextBytes(it) }
    }
}
