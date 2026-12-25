package app.liftbeats.jam

import java.io.DataInputStream
import kotlin.random.Random

/** The shared queue on the host's phone. */
class JamHost(
    files: JamFiles, private val name: () -> String, listener: JamListener,
    /** The guests in the room: id and name. */
    private val guests: () -> Map<String, String>,
    private val maxWaitMs: Long = 25_000,
    send: (to: String?, data: ByteArray, bulk: Boolean) -> Unit,
) : Jam(files, listener, send) {
    /** What one guest last told us. */
    private class Ear(var heardAt: Long = 0, var listening: Boolean = false, var item: Int = 0, var percent: Int = 0, var epoch: Long = 0, var done: Int = 0, var answer: Int = -1)

    private val ears = HashMap<String, Ear>()
    private var items = emptyList<JamItem>()
    private val owners = HashMap<String, MutableSet<String>>() // Who brought which song.
    private var nextId = 1
    private var current: Int? = null
    private var playing = false
    private var waiting = false
    private var waitingSince = 0L
    private var position = 0L
    private var at = 0L
    private var version = Random.nextInt()
    private var list = pack { writeByte(0) }
    private var headDue = 0L

    override val fetches get() = true
    override fun view() = JamView(items, current, playing, position, at, waiting)
    override fun sizeOf(key: String) = items.firstOrNull { it.song.key == key }?.song?.size
    override fun source(song: JamSong): String {
        val here = guests()
        return owners[song.key]?.firstOrNull { it in here } ?: ""
    }

    override fun order(body: ByteArray) { apply(null, name(), body)?.let { (p, title) -> problem(p, title) } }

    /** Null when it worked. */
    private fun apply(owner: String?, by: String, body: ByteArray): Pair<JamProblem, String?>? {
        val d = DataInputStream(body.inputStream())
        val now = jamNow()
        when (d.readByte().toInt()) {
            ADD -> {
                val song = d.readSong()
                if (items.size >= MAX_ITEMS) return JamProblem.QUEUE_FULL to song.title
                if (song.size !in 1..MAX_SIZE || song.durationMs !in 1_000..MAX_LENGTH) return JamProblem.SONG_TOO_LARGE to song.title
                if (owner != null) owners.getOrPut(song.key) { HashSet() } += owner
                items = items + JamItem(nextId++, song, by)
                if (current == null) begin(items.last().id, now)
                listChanged()
            }
            REMOVE -> {
                val id = d.readInt()
                if (id == current) skip(1, now)
                if (id == current) stop() // It was the last one.
                items = items.filter { it.id != id }
                listChanged()
            }
            MOVE -> {
                val id = d.readInt()
                val from = items.indexOfFirst { it.id == id }.also { if (it < 0) return null }
                val to = (from + d.readInt()).coerceIn(items.indices)
                items = items.toMutableList().apply { add(to, removeAt(from)) }
                listChanged()
            }
            PLAY -> if (current == null) items.firstOrNull()?.let { begin(it.id, now) } else if (!playing) { playing = true; if (waiting) waitingSince = now else at = now + LEAD_MS }
            PAUSE -> if (playing) { if (!waiting) position = here(now); playing = false }
            SEEK -> if (d.readInt() == current) { position = d.readLong().coerceIn(0, duration()); at = now + LEAD_MS }
            JUMP -> d.readInt().let { id -> if (items.any { it.id == id }) begin(id, now) }
            NEXT -> if (d.readInt() == current) skip(1, now)
            CLEAR -> { stop(); items = emptyList(); listChanged() }
        }
        changed()
        return null
    }

    private fun duration() = items.firstOrNull { it.id == current }?.song?.durationMs ?: 0
    private fun here(now: Long) = view().positionAt(now).coerceIn(0, duration())

    /** The clock starts when everyone who listens has the song. */
    private fun begin(id: Int, now: Long) { current = id; playing = true; waiting = true; waitingSince = now; position = 0 }
    private fun stop() { current = null; playing = false; waiting = false; position = 0 }
    private fun skip(by: Int, now: Long) {
        val next = items.getOrNull(items.indexOfFirst { it.id == current } + by)
        if (next == null) { if (items.none { it.id == current }) stop() else if (by > 0) stop() } else { val was = playing; begin(next.id, now); playing = was }
    }

    private fun listChanged() {
        version++
        list = pack { writeByte(items.size); items.forEach { writeInt(it.id); writeSong(it.song); writeUTF(it.addedBy) } }
    }

    override fun changed() { headDue = 0 }

    override fun receive(from: String?, kind: Int, d: DataInputStream) {
        val id = from ?: return
        val ear = ears.getOrPut(id) { Ear() }
        when (kind) {
            STATUS -> {
                ear.heardAt = jamNow()
                val sent = d.readLong()
                ear.listening = d.readBoolean(); ear.item = d.readInt(); ear.percent = d.readUnsignedByte()
                say(id) { writeByte(TIME); writeLong(sent); writeLong(jamNow()) }
            }
            LIST_GET -> {
                val v = d.readInt(); val n = d.readUnsignedShort()
                if (v == version && n * LIST_PART < list.size) say(id) { writeByte(LIST); writeInt(v); writeShort(n); write(list, n * LIST_PART, minOf(LIST_PART, list.size - n * LIST_PART)) }
            }
            COMMAND -> {
                val epoch = d.readLong(); val n = d.readInt()
                if (ear.epoch != epoch) { ear.epoch = epoch; ear.done = 0 }
                // Commands repeat until answered, so each one is carried out only once and in order.
                if (n == ear.done + 1) { ear.done = n; ear.answer = apply(id, guests()[id] ?: return, d.readBytes())?.first?.ordinal ?: -1 }
                if (n == ear.done) say(id) { writeByte(DONE); writeLong(epoch); writeInt(n); writeByte(ear.answer) }
            }
        }
    }

    override fun tick(now: Long) {
        val here = guests()
        // Songs of someone who left cannot be fetched any more.
        val lost = items.filter { unusable(it.song) }
        if (lost.isNotEmpty()) {
            if (lost.any { source(it.song) == "" }) problem(JamProblem.OWNER_LEFT, lost.first().song.title)
            if (lost.any { it.id == current }) { val i = items.indexOfFirst { it.id == current }; val next = items.drop(i).firstOrNull { it !in lost }; if (next != null) begin(next.id, now) else stop() }
            items = items - lost.toSet()
            listChanged(); changed()
        }
        val song = items.firstOrNull { it.id == current }?.song
        if (song != null && waiting) {
            val late = here.keys.mapNotNull { ears[it] }.filter { it.listening && now - it.heardAt < 5_000 }.any { it.item != current || it.percent < 100 }
            if (files.has(song.key) && (!late || now - waitingSince > maxWaitMs)) { waiting = false; at = now + LEAD_MS; changed() }
        }
        if (song != null && playing && !waiting && view().positionAt(now) >= song.durationMs) { skip(1, now); changed() }
        if (now >= headDue) {
            headDue = now + if (items.isEmpty()) 2_000 else 500
            if (here.isNotEmpty()) say(null) {
                writeByte(HEAD); writeInt(version); writeInt(list.size); writeInt(current ?: 0)
                writeBoolean(playing); writeBoolean(waiting); writeLong(position); writeLong(at)
            }
            publish()
        }
    }

    private companion object {
        /** Enough time for the message to reach everyone before the music moves. */
        const val LEAD_MS = 350L
        const val MAX_LENGTH = 12 * 3_600_000L
    }
}
