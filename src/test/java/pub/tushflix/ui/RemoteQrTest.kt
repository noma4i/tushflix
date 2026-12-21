package pub.tushflix.ui

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

private const val CREAM = 0xFFFFF5D9.toInt()
private const val ACCENT = 0xFFD92B17.toInt()
private const val ACCENT_PRESSED = 0xFF801C0C.toInt()

class RemoteQrTest {

    private val url = "https://tushflix.noma4i.com/r/#AAAAAAAAAAAAAAAAAAAAAA.BBBBBBBBBBBBBBBBBBBBBB"
    private val matrix = Encoder.encode(url, ErrorCorrectionLevel.H).matrix

    @Test
    fun `the logo pad is small, centered and away from the finders`() {
        assertEquals(76, url.length)
        val qr = qrGeometry(url)
        assertTrue(qr.pad.side > 0 && qr.pad.side <= qr.size * 0.22)
        assertEquals(qr.size, 2 * qr.pad.left + qr.pad.side)
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                val finder = qr.finders.any { it.contains(x, y) }
                assertFalse(finder && qr.pad.contains(x, y))
                if (finder || qr.pad.contains(x, y)) assertFalse(qr.isDot(x, y))
            }
        }
    }

    @Test
    fun `the tile keeps one module of cream and the drawn can its margins`() {
        val plate = requireNotNull(qrPlate(url, 760))
        val qr = plate.qr
        assertEquals(QrArea(qr.pad.left + 1, qr.pad.top + 1, qr.pad.side - 2), qr.tile)
        val can = plate.can()
        val unit = can.width / 200f
        // Drawing bounds of the can with its lid, without the steam, on the 200 x 192 canvas.
        val tileStart = (plate.origin + qr.tile.left * plate.scale).toFloat()
        val tileTop = (plate.origin + qr.tile.top * plate.scale).toFloat()
        val side = (qr.tile.side * plate.scale).toFloat()
        val left = can.left + 64f * unit - tileStart
        val top = can.top + 36.6f * unit - tileTop
        val right = side - (can.left + 144.4f * unit - tileStart)
        val bottom = side - (can.top + 140.1f * unit - tileTop)
        assertEquals(left, right, 0.01f)
        assertEquals(top, bottom, 0.01f)
        assertTrue(minOf(left, top) >= side * 0.17f - 0.01f)
    }

    @Test
    fun `the drawn code still reads with the pad modules flipped`() {
        val qr = qrGeometry(url)
        // Full size on the 380 dp plate at 320 dpi, and about a third of it.
        for (scale in listOf(13, 4)) {
            val side = (qr.size + 2 * QR_QUIET_ZONE_MODULES) * scale
            val pixels = IntArray(side * side) {
                val x = (it % side + 0.5f) / scale - QR_QUIET_ZONE_MODULES
                val y = (it / side + 0.5f) / scale - QR_QUIET_ZONE_MODULES
                color(qr, x, y)
            }
            val source = RGBLuminanceSource(side, side, pixels)
            assertEquals(url, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
        }
    }

    /** The color at [x], [y] in modules: dots, square finders, and a pad with every module inverted. */
    private fun color(qr: QrGeometry, x: Float, y: Float): Int {
        if (x < 0 || y < 0 || x >= qr.size || y >= qr.size) return CREAM
        val column = x.toInt()
        val row = y.toInt()
        val finder = qr.finders.firstOrNull { it.contains(column, row) }
        if (finder != null) {
            val half = finder.side / 2f
            val ring = max(abs(x - finder.left - half), abs(y - finder.top - half))
            return when {
                ring >= half - 1 -> ACCENT_PRESSED
                ring <= half - 2 -> ACCENT
                else -> CREAM
            }
        }
        if (qr.pad.contains(column, row)) return if (matrix[column, row].toInt() == 1) CREAM else ACCENT
        val inDot = hypot(x - column - 0.5f, y - row - 0.5f) <= QR_DOT_DIAMETER / 2
        return if (inDot && qr.isDot(column, row)) ACCENT else CREAM
    }
}
