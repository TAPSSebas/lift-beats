package app.liftbeats.link

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** [from] identifies the sender on its link and can be passed back to [PacketLink.send]. */
class Packet(val from: Any, val data: ByteArray)

/** Carries small packets between phones. Like UDP it may lose them; sessions expect that. */
interface PacketLink : Closeable {
    /** Waits up to [timeoutMs]. Null means nothing arrived. Throws when the link has gone for good. */
    fun receive(timeoutMs: Int): Packet?
    fun send(data: ByteArray, to: Any)
    /** For large transfers, which must never hold up voice. */
    fun sendBulk(data: ByteArray, to: Any) = send(data, to)
    /** False once the link can never work again. */
    val open: Boolean
}

/** Wi-Fi, in any form. */
class UdpLink(private val socket: DatagramSocket) : PacketLink {
    private val buffer = DatagramPacket(ByteArray(Wire.MAX_PACKET), Wire.MAX_PACKET)
    override val open get() = !socket.isClosed

    override fun receive(timeoutMs: Int): Packet? {
        try {
            socket.soTimeout = timeoutMs
            buffer.length = Wire.MAX_PACKET
            socket.receive(buffer)
            return if (buffer.length > 0) Packet(buffer.socketAddress, buffer.data.copyOf(buffer.length)) else null
        } catch (_: SocketTimeoutException) {
            return null
        } catch (e: IOException) {
            if (socket.isClosed) throw e
            // The network can vanish and return. Session timers decide when to give up.
            Thread.sleep(50)
            return null
        }
    }

    override fun send(data: ByteArray, to: Any) {
        try {
            socket.send(DatagramPacket(data, data.size, to as SocketAddress))
        } catch (_: IOException) {
            // Same as a lost packet: heartbeat and loss counters account for it.
        }
    }

    override fun close() = socket.close()
}

fun hostSocket(port: Int): DatagramSocket =
    DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(port)) }

/**
 * One connection that carries a stream of bytes, such as Bluetooth. Packets get a length in front.
 * When the stream is slower than the voice, the oldest packets are dropped, because late voice is
 * worse than missing voice.
 */
class StreamLink(input: InputStream, output: OutputStream, private val closeStream: () -> Unit) : PacketLink {
    private val inbox = ArrayBlockingQueue<Packet>(MAX_WAITING * 4)
    private val outbox = ArrayBlockingQueue<ByteArray>(MAX_WAITING)
    private val bulk = ArrayBlockingQueue<ByteArray>(MAX_BULK)
    private val waiting = Semaphore(0)
    @Volatile override var open = true; private set

    init {
        thread(name = "lift-stream-in", isDaemon = true) {
            try {
                val d = DataInputStream(input)
                while (open) {
                    val size = d.readUnsignedShort()
                    if (size == 0 || size > Wire.MAX_PACKET) break // Out of step; nothing after this can be trusted.
                    val data = ByteArray(size).also(d::readFully)
                    while (!inbox.offer(Packet(PEER, data))) inbox.poll()
                }
            } catch (_: IOException) {
                // Reported through [open].
            }
            close()
        }
        thread(name = "lift-stream-out", isDaemon = true) {
            try {
                val d = DataOutputStream(output.buffered(Wire.MAX_PACKET + 2))
                while (open) {
                    if (!waiting.tryAcquire(200, TimeUnit.MILLISECONDS)) continue
                    val data = outbox.poll() ?: bulk.poll() ?: continue
                    d.writeShort(data.size)
                    d.write(data)
                    d.flush()
                }
            } catch (_: IOException) {
                // Reported through [open].
            }
            close()
        }
    }

    override fun receive(timeoutMs: Int): Packet? =
        inbox.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: if (open) null else throw IOException("The connection closed")

    override fun send(data: ByteArray, to: Any) {
        if (!open) return
        while (!outbox.offer(data)) outbox.poll()
        waiting.release()
    }

    override fun sendBulk(data: ByteArray, to: Any) { if (open && bulk.offer(data)) waiting.release() }

    override fun close() {
        if (!open) return
        // Lets a goodbye leave first.
        if (outbox.isNotEmpty()) Thread.sleep(60)
        open = false
        runCatching(closeStream)
    }

    companion object {
        private const val MAX_BULK = 16
        const val MAX_WAITING = 12 // About a quarter of a second of one voice.
        /** A stream has exactly one other end. */
        val PEER = Any()
    }
}

/** Lets one host serve Wi-Fi and Bluetooth friends at the same time. */
class MultiLink : PacketLink {
    private data class Route(val link: PacketLink, val peer: Any)
    private val links = CopyOnWriteArrayList<PacketLink>()
    private val inbox = LinkedBlockingQueue<Packet>(500)
    @Volatile override var open = true; private set

    fun add(link: PacketLink) {
        if (!open) return link.close()
        links += link
        thread(name = "lift-link", isDaemon = true) {
            try {
                while (open && link.open) link.receive(200)?.let { inbox.offer(Packet(Route(link, it.from), it.data)) }
            } catch (_: IOException) {
                // This one friend's connection ended; the others go on.
            }
            links -= link
            link.close()
        }
    }

    override fun receive(timeoutMs: Int): Packet? = inbox.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
    override fun send(data: ByteArray, to: Any) { (to as Route).link.send(data, to.peer) }
    override fun sendBulk(data: ByteArray, to: Any) { (to as Route).link.sendBulk(data, to.peer) }
    override fun close() { open = false; links.forEach { it.close() } }
}
