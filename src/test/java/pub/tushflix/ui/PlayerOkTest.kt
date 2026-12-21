package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerOkTest {

    private fun ok(ready: Boolean = true, counting: Boolean = false, panel: Boolean = false, overlay: Boolean = false) =
        okAction(ready, counting, panel, overlay)

    @Test
    fun okOverTheBareVideoTogglesPlayback() {
        assertEquals(OkAction.TOGGLE, ok())
    }

    @Test
    fun okCommitsTheCountedSeekWithAndWithoutOverlay() {
        assertEquals(OkAction.COMMIT_SEEK, ok(counting = true))
        assertEquals(OkAction.COMMIT_SEEK, ok(counting = true, overlay = true))
    }

    @Test
    fun okGoesToTheViewsWithOverlayOrPanel() {
        assertEquals(OkAction.PASS, ok(overlay = true))
        assertEquals(OkAction.PASS, ok(panel = true))
    }

    @Test
    fun okDoesNothingNewBeforeFirstReady() {
        assertEquals(OkAction.PASS, ok(ready = false))
    }
}
