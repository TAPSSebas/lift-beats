package app.liftbeats.link

import com.southernstorm.noise.protocol.Noise
import java.security.SecureRandom
import java.util.Base64

/** Everything a friend needs to join. Shown as a QR code; treat it as a secret. */
class Invite(
    val networkName: String,
    val passphrase: String,
    val hostKey: ByteArray,
    val token: ByteArray,
    val port: Int,
    /** The network uses WPA3 instead of WPA2. */
    val wpa3: Boolean = false,
) {
    /** False for a hotspot, whose name and password Android picks anew each time. */
    val isWifiDirect get() = DIRECT.matches(networkName)

    /** Same host and keys, reached through another network. */
    fun onNetwork(name: String, passphrase: String, wpa3: Boolean) = Invite(name, passphrase, hostKey, token, port, wpa3)

    fun encode(): String = listOf(
        PREFIX, b64.encodeToString(networkName.toByteArray()), b64.encodeToString(passphrase.toByteArray()),
        b64.encodeToString(hostKey), b64.encodeToString(token), port.toString(), if (wpa3) "3" else "2",
    ).joinToString(":")

    companion object {
        const val TOKEN_SIZE = 16
        const val KEY_SIZE = 32
        const val DEFAULT_PORT = 47820
        private const val PREFIX = "LB2"
        private val DIRECT = Regex("DIRECT-[A-Za-z0-9]{2}.*")
        private val b64 = Base64.getUrlEncoder().withoutPadding()

        /** Returns null for anything that is not a well-formed Lift Beats code. */
        fun decode(text: String): Invite? {
            val p = text.split(":")
            if (p.size != 7 || p[0] != PREFIX || p[6] !in setOf("2", "3")) return null
            return try {
                val name = String(Base64.getUrlDecoder().decode(p[1]))
                val pass = String(Base64.getUrlDecoder().decode(p[2]))
                val key = Base64.getUrlDecoder().decode(p[3])
                val token = Base64.getUrlDecoder().decode(p[4])
                val port = p[5].toInt()
                if (name.toByteArray().size !in 1..32) return null
                if (pass.length !in 8..63 || key.size != KEY_SIZE || token.size != TOKEN_SIZE || port !in 1024..65535) null
                else Invite(name, pass, key, token, port, wpa3 = p[6] == "3")
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

/** The host's long-lived identity. Reusing it lets friends rejoin without a new scan. */
class HostIdentity(val invite: Invite, val privateKey: ByteArray) {
    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"

        fun create(port: Int = Invite.DEFAULT_PORT): HostIdentity {
            val random = SecureRandom()
            fun text(n: Int) = String(CharArray(n) { ALPHABET[random.nextInt(ALPHABET.length)] })
            val dh = Noise.createDH("25519").apply { generateKeyPair() }
            val pub = ByteArray(dh.publicKeyLength).also { dh.getPublicKey(it, 0) }
            val priv = ByteArray(dh.privateKeyLength).also { dh.getPrivateKey(it, 0) }
            dh.destroy()
            val token = ByteArray(Invite.TOKEN_SIZE).also(random::nextBytes)
            return HostIdentity(Invite("DIRECT-LB-${text(6)}", text(16), pub, token, port), priv)
        }
    }
}
