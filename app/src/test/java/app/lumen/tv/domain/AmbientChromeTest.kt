package app.lumen.tv.domain

import org.junit.Assert.*
import org.junit.Test

class AmbientChromeTest {
    @Test fun lateAutomaticRevealCannotUndoAnExplicitHide() {
        val hidden = AmbientChromeVisibility().toggle()
        assertFalse(hidden.visible)
        assertEquals(hidden, hidden.revealAutomatically())
        assertEquals(hidden, hidden.revealAutomatically().revealAutomatically())
        assertTrue(hidden.toggle().visible)
        assertTrue(hidden.revealFromInput().visible)
    }

    @Test fun automaticTimeoutCanRevealAgainWhenFirstArtworkFinallyArrives() {
        val timedOut = AmbientChromeVisibility().timeout()
        assertFalse(timedOut.visible)
        assertTrue(timedOut.revealAutomatically().visible)
        val hidden = AmbientChromeVisibility().toggle()
        assertEquals(hidden, hidden.timeout())
    }
}
