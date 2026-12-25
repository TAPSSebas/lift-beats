package app.liftbeats.jam

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A queue that everyone in the room shares. The host keeps the only real copy and everyone else asks
 * it for changes, so phones cannot disagree. Songs travel from their owner to the host and on to the
 * others. All work happens on one thread of its own, so that slow storage never delays voice.
 */
abstract class Jam(
    protected val files: JamFiles, private val listener: JamListener,
    /** To a guest by id, or to the host with null. */
    private val send: (to: String?, data: ByteArray, bulk: Boolean) -> Unit,
) {
    private val todo = LinkedBlockingQueue<() -> Unit>(4_000)
    @Volatile private var running = true
    private var pull: Pull? = null
    private val broken = HashMap<String, Int>()
    private var shown: JamView? = null
    private var kept: Set<String>? = null
    private var worker: Thread? = null
    private val part = ByteArray(Pull.PART)

    /** Whether this phone plays along. When off, it does not fetch songs either. */
    @Volatile var listening = true
        set(on) { field = on; run { changed() } }

    fun start() {
        worker = thread(name = "lift-jam") {
            while (running) {
                try {
                    var job = todo.poll(if (pull != null) 10L else if (view().playing) 100L else 500L, TimeUnit.MILLISECONDS)
                    while (job != null) { job(); pull?.tick(jamNow()); job = todo.poll() }
                    if (running) { fetch(); tick(jamNow()) }
                } catch (_: Exception) {
                    // A damaged message, or storage that failed for a moment. The next round tries again.
                    // Nothing that another phone sends may stop this one.
                }
            }
            pull?.cancel()
            files.close()
        }
    }

    fun close() { running = false; todo.clear(); todo.offer {} }

    protected fun run(job: () -> Unit) { if (running) todo.offer(job) }

    // --- What people can do ---

    fun add(song: JamSong) {
        if (song.size !in 1..MAX_SIZE) return listener.onProblem(JamProblem.SONG_TOO_LARGE, song.title)
        command { writeByte(ADD); writeSong(song) }
    }
    fun remove(id: Int) = command { writeByte(REMOVE); writeInt(id) }
    fun move(id: Int, by: Int) = command { writeByte(MOVE); writeInt(id); writeInt(by) }
    fun play() = command { writeByte(PLAY) }
    fun pause() = command { writeByte(PAUSE) }
    /** [id] is the song it was meant for, in case it just changed. */
    fun seek(id: Int, ms: Long) = command { writeByte(SEEK); writeInt(id); writeLong(ms) }
    fun jump(id: Int) = command { writeByte(JUMP); writeInt(id) }
    /** Only skips if [id] is still playing, so two people pressing Next skip one song. */
    fun next(id: Int) = command { writeByte(NEXT); writeInt(id) }
    fun clear() = command { writeByte(CLEAR) }

    private fun command(write: DataOutputStream.() -> Unit) { val body = pack(write); run { order(body) } }

    fun onMessage(from: String?, data: ByteArray) = run {
        val d = DataInputStream(data.inputStream())
        when (val kind = d.readByte().toInt()) {
            GET -> {
                val key = d.readKey()
                serve(from, key, IntArray(d.readUnsignedByte().coerceAtMost(Pull.MAX_ASK)) { d.readInt() })
            }
            PART -> { val key = d.readKey(); val n = d.readInt(); pull?.takeIf { it.song.key == key && it.from == from }?.onPart(n, data, 1 + KEY_SIZE + 4, jamNow()) }
            WAIT -> { val key = d.readKey(); val n = d.readInt(); pull?.takeIf { it.song.key == key && it.from == from }?.onWait(n, jamNow()) }
            else -> receive(from, kind, d)
        }
    }

    protected abstract fun order(body: ByteArray)
    protected abstract fun receive(from: String?, kind: Int, d: DataInputStream)
    protected abstract fun tick(now: Long)
    protected abstract fun changed()
    /** The current state, without the parts that this class fills in. */
    protected abstract fun view(): JamView
    /** Whom to ask for a song. Null means the host; "" means nobody has it. */
    protected abstract fun source(song: JamSong): String?
    /** The host must have every song, because the others get it from there. */
    protected abstract val fetches: Boolean

    protected fun problem(p: JamProblem, title: String?) = listener.onProblem(p, title)
    protected fun say(to: String?, write: DataOutputStream.() -> Unit) = send(to, pack(write), false)

    /** The current song and the next few. */
    protected fun soon(v: JamView = view()): List<JamSong> {
        val at = v.index
        return if (at < 0) emptyList() else v.items.drop(at).take(AHEAD + 1).map { it.song }.distinctBy { it.key }
    }

    protected fun percentOf(song: JamSong) = if (files.has(song.key)) 100 else pull?.takeIf { it.song.key == song.key }?.percent ?: 0

    private fun fetch() {
        val wanted = if (fetches) soon() else emptyList()
        val p = pull
        if (p != null) {
            when {
                // The song that must play now goes before one for later.
                wanted.none { it.key == p.song.key } || (wanted.first().key != p.song.key && !files.has(wanted.first().key) && canFetch(wanted.first())) || source(p.song) != p.from -> { p.cancel(); pull = null }
                p.complete -> {
                    if (!p.finish()) { val n = (broken[p.song.key] ?: 0) + 1; broken[p.song.key] = n; if (n == MAX_TRIES) problem(JamProblem.DAMAGED, p.song.title) }
                    pull = null
                }
                else -> { p.tick(jamNow()); publish(); return }
            }
        }
        val next = wanted.firstOrNull { !files.has(it.key) && canFetch(it) }
        if (next != null) {
            val into = files.receive(next.key, next.size)
            if (into == null) { broken[next.key] = MAX_TRIES; problem(JamProblem.NO_SPACE, next.title) }
            else { val from = source(next); pull = Pull(next, into, from) { ns -> say(from) { writeByte(GET); writeKey(next.key); writeByte(ns.size); ns.forEach(::writeInt) } } }
        } else {
            val v = view()
            // Two played songs stay, for going back.
            val keep = v.items.drop((v.index - 2).coerceAtLeast(0)).take(AHEAD + 3).map { it.song.key }.toSet()
            if (keep != kept) { kept = keep; files.keepOnly(keep) }
        }
        publish()
    }

    private fun canFetch(song: JamSong) = (broken[song.key] ?: 0) < MAX_TRIES && source(song) != ""
    protected fun unusable(song: JamSong) = !files.has(song.key) && !canFetch(song)

    private fun serve(to: String?, key: String, parts: IntArray) {
        val p = pull?.takeIf { it.song.key == key }
        val size = p?.song?.size ?: sizeOf(key)
        if (p == null && (size == null || !files.has(key))) return say(to) { writeByte(WAIT); writeKey(key); writeInt(0) }
        for (n in parts) {
            if (n !in 0 until Pull.partsOf(size!!)) continue
            if (p != null && !p.has(n)) { say(to) { writeByte(WAIT); writeKey(key); writeInt(p.availableHere) }; return }
            val length = Pull.lengthOf(size, n)
            val ok = if (p != null) p.read(n, part, length) else files.read(key, n.toLong() * Pull.PART, part, length)
            if (ok) send(to, pack { writeByte(PART); writeKey(key); writeInt(n); write(part, 0, length) }, true)
        }
    }

    /** Known sizes only, so nobody can ask for a file that is not in the queue. */
    protected abstract fun sizeOf(key: String): Long?

    protected fun publish() {
        val v = view()
        val full = v.copy(percent = v.current?.let { percentOf(it.song) } ?: 100, ready = v.items.map { it.song.key }.filter(files::has).toSet())
        if (full != shown) { shown = full; listener.onView(full) }
    }

    internal companion object {
        const val GET = 1; const val PART = 2; const val WAIT = 3
        const val STATUS = 4; const val TIME = 5; const val HEAD = 6; const val LIST_GET = 7; const val LIST = 8; const val COMMAND = 9; const val DONE = 10
        const val ADD = 1; const val REMOVE = 2; const val MOVE = 3; const val PLAY = 4; const val PAUSE = 5; const val SEEK = 6; const val JUMP = 7; const val NEXT = 8; const val CLEAR = 9
        const val MAX_SIZE = 300_000_000L
        const val MAX_ITEMS = 100
        const val AHEAD = 3
        const val MAX_TRIES = 3
        const val LIST_PART = 1_000

        fun pack(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()
        fun DataOutputStream.writeKey(key: String) = write(ByteArray(KEY_SIZE) { key.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        fun DataInputStream.readKey() = ByteArray(KEY_SIZE).also(::readFully).joinToString("") { "%02x".format(it) }
        fun DataOutputStream.writeSong(s: JamSong) { writeKey(s.key); writeLong(s.size); writeLong(s.durationMs); for (t in listOf(s.title, s.artist, s.album)) writeUTF(t.take(120)) }
        fun DataInputStream.readSong(): JamSong { val key = readKey(); val size = readLong(); val ms = readLong(); if (size !in 1..MAX_SIZE) throw IOException("Impossible size"); return JamSong(key, readUTF().take(120), readUTF().take(120), readUTF().take(120), ms, size) }
    }
}
