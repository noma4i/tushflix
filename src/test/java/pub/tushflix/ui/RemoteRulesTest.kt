package pub.tushflix.ui

import android.view.KeyEvent
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.remote.RemoteState

class RemoteRulesTest {

    @Test
    fun `the badge follows the remote state`() {
        assertEquals(RemoteBadge.NONE, remoteBadge(RemoteState.Off))
        assertEquals(RemoteBadge.NONE, remoteBadge(RemoteState.Connecting))
        assertEquals(RemoteBadge.QR, remoteBadge(RemoteState.Ready("u", 0)))
        assertEquals(RemoteBadge.PHONE, remoteBadge(RemoteState.Ready("u", 2)))
    }

    @Test
    fun `up from the first row enters the badge, down and back leave it`() {
        val up = KeyEvent.KEYCODE_DPAD_UP
        assertEquals(BadgeMove.ENTER, badgeMove(up, visible = true, focused = false, onFirstRow = true))
        assertEquals(BadgeMove.PASS, badgeMove(up, visible = true, focused = false, onFirstRow = false))
        assertEquals(BadgeMove.STAY, badgeMove(up, visible = false, focused = false, onFirstRow = true))
        assertEquals(BadgeMove.PASS, badgeMove(up, visible = false, focused = false, onFirstRow = false))
        fun onBadge(key: Int) = badgeMove(key, visible = true, focused = true, onFirstRow = false)
        assertEquals(BadgeMove.LEAVE, onBadge(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(BadgeMove.LEAVE, onBadge(KeyEvent.KEYCODE_BACK))
        assertEquals(BadgeMove.STAY, onBadge(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(BadgeMove.PASS, onBadge(KeyEvent.KEYCODE_DPAD_CENTER))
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

    @Test
    fun `the qr decodes back and fits the plates in whole pixels`() {
        val url = "https://tushflix.noma4i.com/r/#AAAAAAAAAAAAAAAAAAAAAA.BBBBBBBBBBBBBBBBBBBBBB"
        // Plates of 72 dp and 380 dp at 320 dpi.
        for (plate in listOf(144, 760)) {
            val image = qrImage(url, plate, BLACK, WHITE)!!
            assertTrue(image.side <= plate && image.side % image.scale == 0 && image.scale >= 3)
            // Quiet zone: four light modules before the first dark one.
            val first = image.pixels.indexOfFirst { it == BLACK }
            assertEquals(4 * image.scale, first / image.side)
            assertEquals(4 * image.scale, first % image.side)
            val source = RGBLuminanceSource(image.side, image.side, image.pixels)
            assertEquals(url, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
        }
        assertNull(qrImage(url, 20, BLACK, WHITE))
    }

    private companion object {
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
