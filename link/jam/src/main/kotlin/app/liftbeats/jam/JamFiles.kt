package app.liftbeats.jam

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * The song files of a shared queue: this phone's own songs, read from where they are, and temporary
 * copies of friends' songs. The copies disappear with [close]. Use from one thread, except [file].
 */
class JamFiles(private val dir: File, private val spare: Long = 200_000_000) : Closeable {
    private val own = java.util.concurrent.ConcurrentHashMap<String, () -> FileChannel>()
    private val open = LinkedHashMap<String, FileChannel>()

    init { dir.deleteRecursively(); dir.mkdirs() }

    /** Offers a song of this phone. Reads it once to find its key. */
    fun offer(open: () -> FileChannel): Pair<String, Long> = open().use { ch ->
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(256 * 1024)
        while (ch.read(buffer) >= 0) { buffer.flip(); sha.update(buffer); buffer.clear() }
        val key = name(sha)
        own[key] = open
        key to ch.size()
    }

    fun isOwn(key: String) = own.containsKey(key)
    fun has(key: String) = own.containsKey(key) || file(key).exists()

    /** Where a received song is, once it is complete. */
    fun file(key: String) = File(dir, key)

    fun read(key: String, at: Long, into: ByteArray, length: Int): Boolean {
        val ch = open.getOrPut(key) {
            if (open.size >= 3) open.remove(open.keys.first())?.close()
            own[key]?.invoke() ?: FileChannel.open(file(key).toPath())
        }
        return ch.readAt(at, into, length)
    }

    /** Null when the phone has too little space left. */
    fun receive(key: String, size: Long): Incoming? = if (dir.usableSpace < size + spare) null else Incoming(key)

    /** Removes copies that are not needed soon. */
    fun keepOnly(keys: Set<String>) = dir.listFiles()?.filter { it.name.substringBefore('.') !in keys }?.forEach { open.remove(it.name)?.close(); it.delete() }

    override fun close() { open.values.forEach { it.close() }; open.clear(); dir.deleteRecursively() }

    inner class Incoming(private val key: String) {
        private val part = File(dir, "$key.part")
        private val io = RandomAccessFile(part, "rw")

        fun write(at: Long, data: ByteArray, from: Int) { io.channel.write(ByteBuffer.wrap(data, from, data.size - from), at) }
        fun read(at: Long, into: ByteArray, length: Int) = io.channel.readAt(at, into, length)

        /** False when what arrived is not the song that was promised. */
        fun finish(): Boolean {
            val sha = MessageDigest.getInstance("SHA-256")
            val buffer = ByteBuffer.allocate(256 * 1024)
            io.channel.position(0)
            while (io.channel.read(buffer) >= 0) { buffer.flip(); sha.update(buffer); buffer.clear() }
            io.close()
            return if (name(sha) == key && part.renameTo(file(key))) true else { part.delete(); false }
        }

        fun cancel() { runCatching { io.close() }; part.delete() }
    }

    private companion object {
        fun name(sha: MessageDigest) = sha.digest().take(KEY_SIZE).joinToString("") { "%02x".format(it) }
        fun FileChannel.readAt(at: Long, into: ByteArray, length: Int): Boolean = try {
            val b = ByteBuffer.wrap(into, 0, length)
            while (b.hasRemaining()) if (read(b, at + b.position()) < 0) break
            !b.hasRemaining()
        } catch (_: IOException) { false }
    }
}

internal const val KEY_SIZE = 16
