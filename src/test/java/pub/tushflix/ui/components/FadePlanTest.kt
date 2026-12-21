package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FadePlanTest {

    @Test
    fun `a view already in the asked state does not run`() {
        assertNull(fadePlan(visible = true, shown = true, alpha = 1f))
        assertNull(fadePlan(visible = false, shown = false, alpha = 1f))
    }

    @Test
    fun `fast on off on ends shown and opaque`() {
        val on = fadePlan(visible = true, shown = false, alpha = 1f)
        assertEquals(FadePlan(0f, 1f, FADE_MS, hideAtEnd = false), on)
        // Off in the middle of the fade in, on again in the middle of the fade out.
        val off = fadePlan(visible = false, shown = true, alpha = 0.6f)
        assertEquals(FadePlan(0.6f, 0f, 90, hideAtEnd = true), off)
        val again = fadePlan(visible = true, shown = true, alpha = 0.2f)
        assertEquals(FadePlan(0.2f, 1f, 120, hideAtEnd = false), again)
    }
}
