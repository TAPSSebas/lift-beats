package app.liftbeats.jam

import java.io.DataInputStream
import kotlin.random.Random

/** The shared queue on a friend's phone: a copy of the host's, on the host's clock. */
class JamGuest(files: JamFiles, listener: JamListener, send: (to: String?, data: ByteArray, bulk: Boolean) -> Unit) : Jam(files, listener, send) {
    private class Sample(val rtt: Long, val offset: Long, val at: Long)
    private class Order(val n: Int, val body: ByteArray, var sentAt: Long = 0)

    private val epoch = Random.nextLong()
    private var orders = 0
    private val waitingOrders = ArrayDeque<Order>()
    private val mine = HashMap<String, Long>() // Sizes of songs this phone offered.
    private val samples = ArrayDeque<Sample>()
    private var items = emptyList<JamItem>()
    private var known: Int? = null
    private var version = 0
    private var parts = arrayOfNulls<ByteArray>(0)
    private var listAskedAt = 0L
    private var current: Int? = null
    private var playing = false
    private var waiting = false
    private var position = 0L
    private var hostAt = 0L
    private var statusDue = 0L

    /** Host clock minus our clock, from the quickest recent answer, which says the most. */
    private val offset get() = samples.minByOrNull { it.rtt }?.offset

    override val fetches get() = listening
    override fun source(song: JamSong): String? = null
    override fun sizeOf(key: String) = mine[key] ?: items.firstOrNull { it.song.key == key }?.song?.size
    override fun view(): JamView {
        val o = offset
        // Without a clock yet, wait rather than start at the wrong place.
        return JamView(items, current, playing, position, if (o == null) 0 else hostAt - o, waiting || o == null)
    }
    override fun changed() { statusDue = 0 }

    override fun order(body: ByteArray) {
        if (body[0].toInt() == ADD) DataInputStream(body.inputStream(1, body.size - 1)).readSong().let { mine[it.key] = it.size }
        waitingOrders += Order(++orders, body)
    }

    override fun receive(from: String?, kind: Int, d: DataInputStream) {
        val now = jamNow()
        when (kind) {
            TIME -> {
                val sent = d.readLong(); val host = d.readLong()
                val rtt = now - sent
                if (rtt !in 0..5_000) return
                val before = offset
                samples += Sample(rtt, host + rtt / 2 - now, now)
                while (samples.size > 12) samples.removeFirst()
                if (before == null) publish()
            }
            HEAD -> {
                val v = d.readInt(); val size = d.readInt()
                if (size !in 1..MAX_LIST) return
                if (v != version || parts.isEmpty()) { version = v; parts = arrayOfNulls((size + LIST_PART - 1) / LIST_PART); listAskedAt = 0 }
                val was = current
                current = d.readInt().takeIf { it != 0 }; playing = d.readBoolean(); waiting = d.readBoolean(); position = d.readLong(); hostAt = d.readLong()
                if (current != was) changed()
                publish()
            }
            LIST -> {
                if (d.readInt() != version) return
                val n = d.readUnsignedShort()
                if (n in parts.indices) parts[n] = d.readBytes()
                if (known == version || parts.any { it == null }) return
                val all = parts.fold(ByteArray(0)) { a, b -> a + b!! }
                val r = DataInputStream(all.inputStream())
                items = List(r.readUnsignedByte()) { JamItem(r.readInt(), r.readSong(), r.readUTF()) }
                known = version
                changed(); publish()
            }
            DONE -> {
                if (d.readLong() != epoch || d.readInt() != waitingOrders.firstOrNull()?.n) return
                val done = waitingOrders.removeFirst()
                val p = JamProblem.entries.getOrNull(d.readByte().toInt()) ?: return
                problem(p, if (done.body[0].toInt() == ADD) DataInputStream(done.body.inputStream(1, done.body.size - 1)).readSong().title else null)
            }
        }
    }

    private var lastPercent = -1

    override fun tick(now: Long) {
        val percent = items.firstOrNull { it.id == current }?.let { percentOf(it.song) } ?: 0
        // At once when a song has arrived, because the others may be waiting for it.
        if (now >= statusDue || (percent == 100 && lastPercent != 100)) {
            lastPercent = percent
            statusDue = now + if (samples.size < 8) 120 else 1_000
            say(null) { writeByte(STATUS); writeLong(now); writeBoolean(listening); writeInt(current ?: 0); writeByte(percent) }
        }
        if (known != version && parts.isNotEmpty() && now - listAskedAt > 200) {
            listAskedAt = now
            parts.forEachIndexed { i, p -> if (p == null) say(null) { writeByte(LIST_GET); writeInt(version); writeShort(i) } }
        }
        waitingOrders.firstOrNull()?.let { if (now - it.sentAt > 200) { it.sentAt = now; say(null) { writeByte(COMMAND); writeLong(epoch); writeInt(it.n); write(it.body) } } }
    }

    private companion object { const val MAX_LIST = 200_000 }
}
