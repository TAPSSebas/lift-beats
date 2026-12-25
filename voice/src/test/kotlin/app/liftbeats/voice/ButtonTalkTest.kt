package app.liftbeats.voice

import org.junit.Assert.*
import org.junit.Test

class ButtonTalkTest {
    private val b = ButtonTalk()

    @Test fun `holding talks until the button is let go`() {
        b.onButton(true, 0); assertTrue(b.talking); assertFalse(b.latched)
        b.onButton(false, 2_000); assertFalse(b.talking)
    }
    @Test fun `a short press talks until the next press`() {
        b.onButton(true, 0); b.onButton(false, 60); assertTrue(b.talking); assertTrue(b.latched)
        b.onButton(true, 5_000); b.onButton(false, 5_060); assertFalse(b.talking); assertFalse(b.latched)
        b.onButton(true, 9_000); assertTrue("and works again", b.talking)
    }
    @Test fun `stopping from elsewhere forgets the press`() {
        b.onButton(true, 0); b.stop(); b.onButton(false, 3_000); assertFalse(b.talking)
    }
}
