package app.liftbeats.voice

import org.junit.Assert.*
import org.junit.Test

class LevelTagTest {
    private val packet = byteArrayOf(0x78, 1, 2, 3)
    @Test fun `the level comes back`() { for (db in listOf(0f, -23.4f, -90f)) assertEquals(db, LevelTag.read(LevelTag.add(packet, db))!!, 0.5f) }
    @Test fun `packets from older versions have none`() { assertNull(LevelTag.read(packet)); assertNull(LevelTag.read(ByteArray(0))); assertNull(LevelTag.read(ByteArray(40))) }
    @Test fun `other kinds of packets are left alone`() { val two = byteArrayOf(0x79, 1, 2); assertArrayEquals(two, LevelTag.add(two, -20f)) }
}
