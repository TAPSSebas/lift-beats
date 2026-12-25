package app.liftbeats.voice

import app.liftbeats.link.VoiceFrame
import app.liftbeats.voice.JitterBuffer.Out
import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class JitterBufferTest {
    private fun f(seq: Int, last: Boolean = false) = VoiceFrame(1, seq, last, byteArrayOf(1))
    private fun JitterBuffer.drain(n: Int) = List(n) { pop() }
    private fun List<Out>.seqs() = filterIsInstance<Out.Play>().map { it.frame.seq }

    @Test fun `waits for a cushion then plays in order despite reordering`() {
        val b = JitterBuffer(); b.push(f(1)); assertTrue(b.pop() is Out.Silence)
        b.push(f(0)); b.push(f(2)); b.push(f(3))
        assertEquals(listOf(0, 1, 2, 3), b.drain(4).seqs())
    }

    @Test fun `reports a gap and offers the next frame for recovery`() {
        val b = JitterBuffer(); listOf(0, 1, 3, 4).forEach { b.push(f(it)) }
        val out = b.drain(5)
        assertEquals(listOf(0, 1, 3, 4), out.seqs()); assertEquals(3, (out[2] as Out.Lost).next?.seq); assertEquals(1, b.lost)
    }

    @Test fun `end of talking is silence not loss and the next burst plays`() {
        val b = JitterBuffer(); b.push(f(0)); b.push(f(1)); b.push(f(2, last = true))
        val out = b.drain(10); assertEquals(3, out.seqs().size); assertEquals(0, b.lost)
        (3..6).forEach { b.push(f(it)) }; assertEquals(listOf(3, 4, 5, 6), b.drain(4).seqs())
    }

    @Test fun `single frame burst is still played`() {
        val b = JitterBuffer(); b.push(f(0)); assertEquals(listOf(0), b.drain(8).seqs())
    }

    @Test fun `stops concealing after the speaker vanishes`() {
        val b = JitterBuffer(); (0..3).forEach { b.push(f(it)) }
        val out = b.drain(60); assertTrue(out.takeLast(40).all { it is Out.Silence }); assertEquals(10, out.count { it is Out.Lost }); assertEquals("nothing was really lost", 0, b.lost)
    }

    @Test fun `catches up after a stall instead of staying late`() {
        val b = JitterBuffer(); (0 until 40).forEach { b.push(f(it)) }
        b.pop(); assertTrue("depth ${b.depth}", b.depth <= b.targetDepth)
    }

    @Test fun `sender restart is accepted`() {
        val b = JitterBuffer(); (1000..1004).forEach { b.push(f(it)) }; b.drain(3)
        (0..4).forEach { b.push(f(it)) }; assertTrue(b.drain(12).seqs().containsAll(listOf(0, 1, 2, 3, 4)))
    }

    /** Wi-Fi that sleeps between beacons, or a busy sender, delivers voice in clumps. */
    @Test fun `voice that arrives in clumps is played, and the delay goes away afterwards`() {
        for (clump in listOf(100, 160, 200)) {
            val b = JitterBuffer(); val total = 3_000; var good = 0; var next = 0; val late = ArrayList<Int>()
            for (t in 0 until total) {
                val now = t * 20; val until = if (now < 30_000) now / clump * clump / 20 else t // Calm after half a minute.
                while (next < until) b.push(f(next++))
                if (b.pop() is Out.Play) good++
                if (t > total - 100) late += b.depth
            }
            assertTrue("$clump ms: played $good", good > total * 0.97); assertTrue("depth at the end ${late.max()}", late.max() <= 5)
        }
    }

    @Test fun `steady talk with 60 ms jitter and 2 percent loss stays mostly intact`() {
        val rnd = Random(4); val b = JitterBuffer(); val total = 5_000
        val arrivals = (0 until total).filter { rnd.nextInt(100) >= 2 }
            .map { it to it * 20 + rnd.nextInt(60) }.sortedBy { it.second }.toMutableList()
        var good = 0; var maxDepth = 0
        for (t in 0 until total * 20 + 400 step 20) {
            while (arrivals.isNotEmpty() && arrivals[0].second <= t) b.push(f(arrivals.removeAt(0).first))
            if (b.pop() is Out.Play) good++
            maxDepth = maxOf(maxDepth, b.depth)
        }
        assertTrue("played $good", good > total * 0.95); assertTrue("depth $maxDepth", maxDepth <= 12)
    }
}
