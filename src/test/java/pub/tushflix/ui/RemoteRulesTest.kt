package pub.tushflix.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.remote.RemoteState

class RemoteRulesTest {

    @Test
    fun `the dot shows only while a phone is connected`() {
        assertFalse(remoteDot(RemoteState.Off))
        assertFalse(remoteDot(RemoteState.Connecting))
        assertFalse(remoteDot(RemoteState.Ready("u", 0)))
        assertTrue(remoteDot(RemoteState.Ready("u", 2)))
    }

    @Test
    fun `the overlay keeps keys from home`() {
        assertEquals(OverlayKey.CLOSE, overlayKey(KeyEvent.KEYCODE_BACK, qrFocused = false))
        assertEquals(OverlayKey.CLOSE, overlayKey(KeyEvent.KEYCODE_DPAD_CENTER, qrFocused = true))
        assertEquals(OverlayKey.PASS, overlayKey(KeyEvent.KEYCODE_DPAD_CENTER, qrFocused = false))
        assertEquals(OverlayKey.FOCUS_BUTTON, overlayKey(KeyEvent.KEYCODE_DPAD_DOWN, qrFocused = true))
        assertEquals(OverlayKey.FOCUS_QR, overlayKey(KeyEvent.KEYCODE_DPAD_UP, qrFocused = false))
        assertEquals(OverlayKey.CONSUME, overlayKey(KeyEvent.KEYCODE_SEARCH, qrFocused = true))
        assertEquals(OverlayKey.PASS, overlayKey(KeyEvent.KEYCODE_VOLUME_UP, qrFocused = true))
    }
}
