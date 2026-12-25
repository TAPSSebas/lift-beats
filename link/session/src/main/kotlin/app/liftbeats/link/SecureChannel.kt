package app.liftbeats.link

import com.southernstorm.noise.protocol.CipherState
import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import java.nio.ByteBuffer
import java.security.GeneralSecurityException

internal const val NOISE_PROTOCOL = "Noise_NK_25519_ChaChaPoly_SHA256"
private val PROLOGUE = "LiftBeats/1".toByteArray()

internal fun newHandshake(role: Int): HandshakeState =
    HandshakeState(NOISE_PROTOCOL, role).apply { setPrologue(PROLOGUE, 0, PROLOGUE.size) }

/**
 * Encrypts datagrams after a Noise handshake. UDP can drop, reorder or duplicate packets, so each
 * one carries its counter, and a sliding window rejects anything seen before.
 */
internal class SecureChannel(pair: CipherStatePair) {
    private val tx: CipherState = pair.sender
    private val rx: CipherState = pair.receiver
    private var counter = 0L
    private var highest = -1L
    private val received = LongArray(WINDOW) { -1 }

    /** Layout: type byte, 8-byte counter, ciphertext. */
    @Synchronized
    fun seal(type: Byte, plain: ByteArray): ByteArray {
        val out = ByteArray(HEADER + plain.size + tx.macLength)
        ByteBuffer.wrap(out).put(type).putLong(counter)
        tx.setNonce(counter++)
        tx.encryptWithAd(null, plain, 0, out, HEADER, plain.size)
        return out
    }

    /** Returns null if the packet is forged, damaged, replayed or too old. */
    @Synchronized
    fun open(packet: ByteArray, length: Int): ByteArray? {
        if (length < HEADER + rx.macLength) return null
        val n = ByteBuffer.wrap(packet, 1, 8).long
        if (n < 0 || seen(n)) return null
        val out = ByteArray(length - HEADER)
        val size = try {
            rx.setNonce(n)
            rx.decryptWithAd(null, packet, HEADER, out, 0, length - HEADER)
        } catch (_: GeneralSecurityException) {
            return null
        }
        markSeen(n)
        return out.copyOf(size)
    }

    private fun seen(n: Long) = n <= highest - WINDOW || received[(n % WINDOW).toInt()] == n

    private fun markSeen(n: Long) {
        received[(n % WINDOW).toInt()] = n
        if (n > highest) highest = n
    }

    companion object {
        const val HEADER = 9
        /** Wide enough that voice overtaken by a burst of song data still counts. */
        const val WINDOW = 1024
    }
}
