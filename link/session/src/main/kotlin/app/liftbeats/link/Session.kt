package app.liftbeats.link

/** One encoded voice frame. [last] marks the end of a stretch of talking. */
class VoiceFrame(val sender: Int, val seq: Int, val last: Boolean, val opus: ByteArray)

enum class MemberState { CONNECTED, RECONNECTING }

data class Member(
    val id: Int, val name: String, val state: MemberState, val rttMs: Int?,
    val muted: Boolean = false, val onCall: Boolean = false,
)

enum class SessionState { CONNECTING, CONNECTED, RECONNECTING, CLOSED }

enum class CloseReason { LOCAL, HOST_LEFT, TIMED_OUT, FULL }

/** Callbacks arrive on the session's network thread and must return quickly. */
interface SessionListener {
    fun onState(state: SessionState, reason: CloseReason?) {}
    fun onMembers(members: List<Member>) {}
    fun onVoice(frame: VoiceFrame) {}
    /** A message for another part of the app. [from] is a guest's lasting id on the host, and null on a guest. */
    fun onApp(from: String?, data: ByteArray) {}
    /** Host only: the people nearby who are waiting for an answer. */
    fun onJoinRequests(requests: List<JoinRequest>) {}
}

interface Session {
    fun start()
    fun sendVoice(seq: Int, last: Boolean, opus: ByteArray)
    /** Tells the others why this person is quiet. */
    fun setStatus(muted: Boolean, onCall: Boolean)
    /**
     * Sends up to [MAX_APP] bytes that may get lost. A guest always reaches the host; the host picks a
     * guest, or everyone with null. [bulk] data never delays voice and is dropped first.
     */
    fun sendApp(data: ByteArray, to: String? = null, bulk: Boolean = false)
    fun close()

    companion object { const val MAX_APP = 1300 }
}

/** Overridden by tests so timeouts do not take minutes. */
class Timing(
    val heartbeatMs: Long = 1_000,
    val lostAfterMs: Long = 3_000,
    val giveUpAfterMs: Long = 120_000,
    val retryMinMs: Long = 500,
    val retryMaxMs: Long = 15_000,
)

internal object Wire {
    const val HELLO: Byte = 1
    const val WELCOME: Byte = 2
    const val DATA: Byte = 3

    const val AUDIO: Byte = 1
    const val PING: Byte = 2
    const val PONG: Byte = 3
    const val ROSTER: Byte = 4
    const val BYE: Byte = 5
    const val STATUS: Byte = 6
    const val APP: Byte = 7 // Added in 1.0. Older versions ignore it.
    const val MAX_PACKET = 1400
    const val MAX_NAME = 40
    const val GUEST_ID_SIZE = 8

    fun audio(f: VoiceFrame): ByteArray = java.nio.ByteBuffer.allocate(7 + f.opus.size)
        .put(AUDIO).put(f.sender.toByte()).putInt(f.seq).put(if (f.last) 1 else 0).put(f.opus).array()

    fun readAudio(p: ByteArray): VoiceFrame? {
        if (p.size < 7) return null
        val b = java.nio.ByteBuffer.wrap(p, 1, p.size - 1)
        val sender = b.get().toInt()
        val seq = b.int
        val last = b.get() != 0.toByte()
        return VoiceFrame(sender, seq, last, p.copyOfRange(7, p.size))
    }

    fun time(kind: Byte, nanos: Long): ByteArray = java.nio.ByteBuffer.allocate(9).put(kind).putLong(nanos).array()
    fun readTime(p: ByteArray): Long? = if (p.size == 9) java.nio.ByteBuffer.wrap(p, 1, 8).long else null

    /** Trims without splitting a multi-byte character. */
    fun nameBytes(name: String): ByteArray {
        var s = name.trim().ifEmpty { "Friend" }
        while (s.toByteArray().size > MAX_NAME) s = s.substring(0, s.offsetByCodePoints(s.length, -1))
        return s.toByteArray()
    }

    fun roster(members: List<Member>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        d.writeByte(ROSTER.toInt())
        d.writeByte(members.size)
        members.forEach { d.writeByte(it.id); d.writeByte(it.state.ordinal); d.writeUTF(it.name) }
        // Added in 0.7. Older versions stop reading before this.
        members.forEach { d.writeByte(flags(it.muted, it.onCall)) }
        return out.toByteArray()
    }

    fun flags(muted: Boolean, onCall: Boolean) = (if (muted) 1 else 0) or (if (onCall) 2 else 0)

    fun readRoster(p: ByteArray): List<Member>? = try {
        val d = java.io.DataInputStream(p.inputStream(1, p.size - 1))
        List(d.readUnsignedByte()) {
            val id = d.readUnsignedByte()
            val state = MemberState.entries.getOrNull(d.readUnsignedByte()) ?: return null
            Member(id, d.readUTF(), state, null)
        }.map { m ->
            val f = d.read() // -1 from older versions.
            if (f < 0) m else m.copy(muted = f and 1 != 0, onCall = f and 2 != 0)
        }
    } catch (_: java.io.IOException) {
        null
    }
}
