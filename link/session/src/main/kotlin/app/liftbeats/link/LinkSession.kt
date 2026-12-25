package app.liftbeats.link

import java.io.IOException
import kotlin.concurrent.thread

/** Owns the link and its receive thread, which also drives timers. */
abstract class LinkSession(protected val link: PacketLink, protected val listener: SessionListener) : Session {
    @Volatile protected var running = false
    private var worker: Thread? = null

    /** False when the link below can never work again, such as a broken Bluetooth connection. */
    val linkOpen get() = link.open

    protected fun nowMs() = System.nanoTime() / 1_000_000

    override fun start() {
        check(worker == null) { "Session already started" }
        running = true
        worker = thread(name = "lift-session") {
            try {
                while (running) {
                    try {
                        link.receive(50)?.let { onPacket(it.data, it.data.size, it.from) }
                    } catch (_: IOException) {
                        if (running) onLinkGone()
                    }
                    if (running) onTick(nowMs())
                }
            } finally {
                link.close()
            }
        }
    }

    protected abstract fun onPacket(data: ByteArray, length: Int, from: Any)
    protected abstract fun onTick(now: Long)
    protected open fun onLinkGone() { Thread.sleep(50) }
    protected fun transmit(data: ByteArray, to: Any, bulk: Boolean = false) = if (bulk) link.sendBulk(data, to) else link.send(data, to)
    protected fun stopWorker() { running = false }
}
