package app.liftbeats.music
import org.junit.Assert.*
import org.junit.Test
class ScrubSpeedTest {
    @Test fun `further away is finer`() { assertEquals(1f, scrubSpeed(-20f, 100f)); assertTrue(scrubSpeed(150f, 100f) < 1f); assertTrue(scrubSpeed(400f, 100f) < scrubSpeed(150f, 100f)) }
}
