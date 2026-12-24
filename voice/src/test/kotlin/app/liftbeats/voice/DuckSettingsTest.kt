package app.liftbeats.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class DuckSettingsTest {
    @Test fun `decibels become player volume`() {
        assertEquals(0.316f, DuckSettings(true, 10).volume, 0.001f)
        assertEquals(0.1f, DuckSettings(true, 20).volume, 0.001f)
    }
    @Test fun `off leaves music alone`() = assertEquals(1f, DuckSettings(false, 20).volume, 0f)
    @Test fun `values outside the range are limited`() {
        assertEquals(DuckSettings(true, 30).volume, DuckSettings(true, 99).volume, 0f)
        assertEquals(DuckSettings(true, 3).volume, DuckSettings(true, -5).volume, 0f)
    }
}
