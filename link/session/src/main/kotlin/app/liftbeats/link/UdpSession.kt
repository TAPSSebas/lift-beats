package app.liftbeats.link

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** Owns the socket and its receive thread, which also drives timers. */
abstract class UdpSession(protected val socket: DatagramSocket, protected val listener: SessionListener) : Session {
    @Volatile protected var running = false
    private var worker: Thread? = null

    protected fun nowMs() = System.nanoTime() / 1_000_000

    override fun start() {
        check(worker == null) { "Session already started" }
        running = true
        socket.soTimeout = 50
        worker = thread(name = "lift-session") {
            val packet = DatagramPacket(ByteArray(Wire.MAX_PACKET), Wire.MAX_PACKET)
            try {
                while (running) {
                    try {
                        packet.length = Wire.MAX_PACKET
                        socket.receive(packet)
                        if (packet.length > 0) onPacket(packet.data, packet.length, packet.socketAddress)
                    } catch (_: SocketTimeoutException) {
                        // Nothing arrived; timers still need to run.
                    } catch (_: IOException) {
                        // The link can vanish and return. Timers decide when to give up.
                        if (running && !socket.isClosed) Thread.sleep(50)
                    }
                    if (running) onTick(nowMs())
                }
            } finally {
                socket.close()
            }
        }
    }

    protected abstract fun onPacket(data: ByteArray, length: Int, from: SocketAddress)
    protected abstract fun onTick(now: Long)

    protected fun transmit(data: ByteArray, to: SocketAddress) {
        try {
            socket.send(DatagramPacket(data, data.size, to))
        } catch (_: IOException) {
            // Same as a lost packet: heartbeat and loss counters account for it.
        }
    }

    protected fun stopWorker() { running = false }
}

fun hostSocket(port: Int): DatagramSocket =
    DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(port)) }
