package app.liftbeats.link

import com.southernstorm.noise.protocol.Noise
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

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

    /**
     * A Wi-Fi Direct name and password can be worked out from the token, so only the token and the
     * host's key are needed. That keeps the link short and the QR code easy to scan.
     */
    fun encode(): String {
        val (name, pass) = networkFor(token)
        val short = networkName == name && passphrase == pass && port == DEFAULT_PORT && !wpa3
        return if (short) SHORT_PREFIX + Base32.encode(token + hostKey) else encodeFull()
    }

    private fun encodeFull(): String = listOf(
        PREFIX, b64.encodeToString(networkName.toByteArray()), b64.encodeToString(passphrase.toByteArray()),
        b64.encodeToString(hostKey), b64.encodeToString(token), port.toString(), if (wpa3) "3" else "2",
    ).joinToString(":")

    companion object {
        const val TOKEN_SIZE = 16
        const val KEY_SIZE = 32
        const val DEFAULT_PORT = 47820
        private const val PREFIX = "LB2"
        private const val SHORT_PREFIX = "LB3"
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"

        /** The Wi-Fi Direct name and password that belong to [token]. */
        internal fun networkFor(token: ByteArray): Pair<String, String> {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(token, "HmacSHA256")) }
            fun text(label: String, n: Int): String {
                val bytes = mac.doFinal("LiftBeats/$label".toByteArray())
                return String(CharArray(n) { ALPHABET[(bytes[it].toInt() and 0xff) % ALPHABET.length] })
            }
            return "DIRECT-LB-${text("name", 6)}" to text("password", 20)
        }

        fun forWifiDirect(hostKey: ByteArray, token: ByteArray): Invite {
            val (name, pass) = networkFor(token)
            return Invite(name, pass, hostKey, token, DEFAULT_PORT)
        }
        private val DIRECT = Regex("DIRECT-[A-Za-z0-9]{2}.*")
        private val b64 = Base64.getUrlEncoder().withoutPadding()

        /** Returns null for anything that is not a well-formed Lift Beats code. */
        fun decode(text: String): Invite? {
            if (text.startsWith(SHORT_PREFIX)) {
                val data = Base32.decode(text.drop(SHORT_PREFIX.length)) ?: return null
                if (data.size != TOKEN_SIZE + KEY_SIZE) return null
                return forWifiDirect(data.copyOfRange(TOKEN_SIZE, data.size), data.copyOf(TOKEN_SIZE))
            }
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
        fun create(): HostIdentity {
            val dh = Noise.createDH("25519").apply { generateKeyPair() }
            val pub = ByteArray(dh.publicKeyLength).also { dh.getPublicKey(it, 0) }
            val priv = ByteArray(dh.privateKeyLength).also { dh.getPrivateKey(it, 0) }
            dh.destroy()
            val token = ByteArray(Invite.TOKEN_SIZE).also { SecureRandom().nextBytes(it) }
            return HostIdentity(Invite.forWifiDirect(pub, token), priv)
        }
    }
}
