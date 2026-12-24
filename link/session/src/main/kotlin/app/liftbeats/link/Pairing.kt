package app.liftbeats.link

import com.southernstorm.noise.protocol.HandshakeState
import com.southernstorm.noise.protocol.Noise
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom

/** Someone nearby who wants to join without an invite. Both phones show [code]; the people compare it. */
data class JoinRequest(val id: Long, val name: String, val code: String)

/**
 * Hands an invite to a phone that found the room by itself. The same idea as Bluetooth's number
 * comparison: the guest first commits to a secret, then both sides reveal, and both show a code
 * made from everything said. Someone in the middle must fix their own values before they can know
 * the code, so they have one chance in a million of both phones showing the same one.
 */
internal object Pairing {
    const val ASK: Byte = 10
    const val OFFER: Byte = 11
    const val REVEAL: Byte = 12
    const val GRANT: Byte = 13
    const val DENY: Byte = 14
    const val SIZE = 32
    private val LABEL = "LiftBeats pairing 1".toByteArray()

    fun random() = ByteArray(SIZE).also { SecureRandom().nextBytes(it) }
    fun commit(guestKey: ByteArray, guestNonce: ByteArray): ByteArray = hash(LABEL, guestKey, guestNonce)

    fun code(hostKey: ByteArray, hostNonce: ByteArray, guestKey: ByteArray, guestNonce: ByteArray): String {
        val n = ByteBuffer.wrap(hash(LABEL, hostKey, hostNonce, guestKey, guestNonce)).long.mod(1_000_000L)
        return "%06d".format(n).chunked(3).joinToString(" ")
    }

    /** Every part but the label has a fixed size, so joining them is unambiguous. */
    private fun hash(vararg parts: ByteArray) = MessageDigest.getInstance("SHA-256").apply { parts.forEach(::update) }.digest()

    /** Encrypts [text] so that only the holder of [guestKey] can read it. */
    fun sealFor(guestKey: ByteArray, text: String): ByteArray {
        val plain = text.toByteArray()
        val hs = newHandshake(HandshakeState.INITIATOR)
        try {
            hs.remotePublicKey.setPublicKey(guestKey, 0)
            hs.start()
            val out = ByteArray(plain.size + 128)
            out[0] = GRANT
            return out.copyOf(1 + hs.writeMessage(out, 1, plain, 0, plain.size))
        } finally {
            hs.destroy()
        }
    }

    fun open(privateKey: ByteArray, packet: ByteArray): String? {
        val hs = newHandshake(HandshakeState.RESPONDER)
        return try {
            hs.localKeyPair.setPrivateKey(privateKey, 0)
            hs.start()
            val out = ByteArray(packet.size)
            String(out, 0, hs.readMessage(packet, 1, packet.size - 1, out, 0))
        } catch (_: GeneralSecurityException) {
            null
        } finally {
            hs.destroy()
        }
    }
}

/** The host's side. Called from the session's network thread, except [answer]. */
internal class PairingDesk(
    private val hostKey: ByteArray, private val hostName: String, private val invite: () -> String,
    private val send: (ByteArray, Any) -> Unit, private val onRequests: (List<JoinRequest>) -> Unit,
) {
    private class Visitor(val from: Any, val ask: ByteArray, val name: String, val nonce: ByteArray, val since: Long) {
        var guestKey: ByteArray? = null
        var request: JoinRequest? = null
        var reply: ByteArray? = null
    }
    private val visitors = LinkedHashMap<Any, Visitor>()
    private val refused = HashMap<Any, Long>()
    private var nextId = 1L

    @Synchronized
    fun onPacket(p: ByteArray, from: Any, now: Long) {
        when (p[0]) {
            Pairing.ASK -> {
                if (p.size !in 1 + Pairing.SIZE + 1..1 + Pairing.SIZE + Wire.MAX_NAME || (refused[from] ?: 0) > now) return
                val known = visitors[from]
                val v = if (known != null && known.ask.contentEquals(p)) known else {
                    // Only a few at a time, so nobody can flood the host with questions.
                    if (known == null && visitors.size >= MAX_VISITORS) return
                    Visitor(from, p, String(p, 1 + Pairing.SIZE, p.size - 1 - Pairing.SIZE), Pairing.random(), now).also { visitors[from] = it; publish() }
                }
                send(byteArrayOf(Pairing.OFFER) + hostKey + v.nonce + Wire.nameBytes(hostName), from)
            }
            Pairing.REVEAL -> {
                val v = visitors[from] ?: return
                v.reply?.let { send(it, from); return }
                if (v.request != null || p.size != 1 + 2 * Pairing.SIZE) return
                val key = p.copyOfRange(1, 1 + Pairing.SIZE)
                val nonce = p.copyOfRange(1 + Pairing.SIZE, p.size)
                if (!MessageDigest.isEqual(Pairing.commit(key, nonce), v.ask.copyOfRange(1, 1 + Pairing.SIZE))) { visitors.remove(from); return }
                v.guestKey = key
                v.request = JoinRequest(nextId++, v.name, Pairing.code(hostKey, v.nonce, key, nonce))
                publish()
            }
        }
    }

    @Synchronized
    fun answer(id: Long, allow: Boolean, now: Long) {
        val v = visitors.values.firstOrNull { it.request?.id == id } ?: return
        val reply = if (allow) Pairing.sealFor(v.guestKey!!, invite()) else byteArrayOf(Pairing.DENY)
        v.reply = reply // The guest keeps asking until an answer arrives, so a lost one is repeated.
        if (!allow) refused[v.from] = now + REFUSED_MS
        send(reply, v.from)
        publish()
    }

    @Synchronized
    fun onTick(now: Long) {
        if (visitors.values.removeAll { now - it.since > VISIT_MS }) publish()
        refused.values.removeAll { it < now }
    }

    private fun publish() = onRequests(visitors.values.filter { it.reply == null }.mapNotNull { it.request })

    private companion object {
        const val MAX_VISITORS = 4
        const val VISIT_MS = 90_000L
        const val REFUSED_MS = 30_000L
    }
}

sealed interface PairingResult {
    class Joined(val invite: Invite) : PairingResult
    data object Refused : PairingResult
    data object NoAnswer : PairingResult
    data object Cancelled : PairingResult
}

/** The guest's side. [run] blocks until there is an answer; the others may be called from any thread. */
class PairingGuest(private val link: PacketLink, private val host: Any, private val name: String, private val onCode: (host: String, code: String) -> Unit) {
    @Volatile private var confirmed = false
    @Volatile private var cancelled = false

    /** The user says that both phones show the same code. */
    fun confirm() { confirmed = true }
    fun cancel() { cancelled = true }

    fun run(timeoutMs: Long = 90_000): PairingResult = try { ask(timeoutMs) } catch (_: IOException) { PairingResult.NoAnswer }

    private fun ask(timeoutMs: Long): PairingResult {
        val dh = Noise.createDH("25519").apply { generateKeyPair() }
        val key = ByteArray(dh.publicKeyLength).also { dh.getPublicKey(it, 0) }
        val secret = ByteArray(dh.privateKeyLength).also { dh.getPrivateKey(it, 0) }
        dh.destroy()
        val nonce = Pairing.random()
        val ask = byteArrayOf(Pairing.ASK) + Pairing.commit(key, nonce) + Wire.nameBytes(name)
        val reveal = byteArrayOf(Pairing.REVEAL) + key + nonce
        var hostKey: ByteArray? = null
        var invite: Invite? = null
        val end = System.nanoTime() + timeoutMs * 1_000_000
        var next = 0L
        while (System.nanoTime() < end) {
            if (cancelled) return PairingResult.Cancelled
            invite?.let { if (confirmed) return PairingResult.Joined(it) }
            if (invite == null && System.nanoTime() >= next) {
                link.send(if (hostKey == null) ask else reveal, host)
                next = System.nanoTime() + RETRY_NANOS
            }
            val p = link.receive(50) ?: continue
            if (p.from != host || p.data.isEmpty()) continue
            when (p.data[0]) {
                Pairing.OFFER -> if (hostKey == null && p.data.size in 1 + 2 * Pairing.SIZE + 1..1 + 2 * Pairing.SIZE + Wire.MAX_NAME) {
                    // The first offer counts. Accepting another one later would give a second chance to guess.
                    val offered = p.data.copyOfRange(1, 1 + Pairing.SIZE)
                    val hostNonce = p.data.copyOfRange(1 + Pairing.SIZE, 1 + 2 * Pairing.SIZE)
                    hostKey = offered
                    next = 0
                    onCode(String(p.data, 1 + 2 * Pairing.SIZE, p.data.size - 1 - 2 * Pairing.SIZE), Pairing.code(offered, hostNonce, key, nonce))
                }
                Pairing.GRANT -> if (hostKey != null && invite == null) {
                    // The invite must belong to the very host whose code was compared.
                    invite = Pairing.open(secret, p.data)?.let(Invite::decode)?.takeIf { it.hostKey.contentEquals(hostKey) }
                }
                Pairing.DENY -> if (hostKey != null) return PairingResult.Refused
            }
        }
        return PairingResult.NoAnswer
    }

    private companion object { const val RETRY_NANOS = 700_000_000L }
}

/**
 * A short public name for a room, so that a phone holding the invite recognises it nearby. It
 * changes every hour, so nobody else can follow a phone around by it.
 */
object RoomTag {
    const val SIZE = 6
    fun of(invite: Invite, atMs: Long = System.currentTimeMillis()): ByteArray = tag(invite, atMs / HOUR)
    fun matches(tag: ByteArray, invite: Invite, atMs: Long = System.currentTimeMillis()) =
        (-1L..1L).any { tag(invite, atMs / HOUR + it).contentEquals(tag) } // Clocks differ a little.

    private fun tag(invite: Invite, hour: Long): ByteArray = javax.crypto.Mac.getInstance("HmacSHA256").run {
        init(javax.crypto.spec.SecretKeySpec(invite.token, "HmacSHA256"))
        doFinal("LiftBeats/tag/$hour".toByteArray()).copyOf(SIZE)
    }
    private const val HOUR = 3_600_000L
}
