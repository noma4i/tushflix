package pub.tushflix.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStartOverlayTest {

    @Test
    fun overlayIsOffBeforeFirstReady() {
        assertFalse(StartOverlay().allowed())
    }

    @Test
    fun overlayIsOnAfterFirstReady() {
        val overlay = StartOverlay()
        assertTrue(overlay.markReady())
        assertTrue(overlay.allowed())
    }

    @Test
    fun secondReadyOfSameMediaDoesNotRelease() {
        val overlay = StartOverlay()
        overlay.markReady()
        assertFalse(overlay.markReady())
        assertTrue(overlay.allowed())
    }

    @Test
    fun newMediaResetsOverlayToOff() {
        val overlay = StartOverlay()
        overlay.markReady()
        overlay.reset()
        assertFalse(overlay.allowed())
        assertTrue(overlay.markReady())
    }
}
