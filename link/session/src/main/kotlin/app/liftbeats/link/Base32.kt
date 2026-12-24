package app.liftbeats.link

/** RFC 4648 without padding. Capitals and digits only, which QR codes store compactly. */
internal object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun encode(data: ByteArray): String = buildString {
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = ((buffer shl 8) or (b.toInt() and 0xff)) and 0xffff
            bits += 8
            while (bits >= 5) { bits -= 5; append(ALPHABET[(buffer shr bits) and 31]) }
        }
        if (bits > 0) append(ALPHABET[(buffer shl (5 - bits)) and 31])
    }

    fun decode(text: String): ByteArray? {
        val out = ByteArray(text.length * 5 / 8)
        var buffer = 0
        var bits = 0
        var n = 0
        for (c in text) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = ((buffer shl 5) or v) and 0xffff
            bits += 5
            if (bits >= 8) { bits -= 8; out[n++] = (buffer shr bits).toByte() }
        }
        return out
    }
}
