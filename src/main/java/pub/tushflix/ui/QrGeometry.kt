package pub.tushflix.ui

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Pure module geometry of the branded QR (spec 12 P3, "QR look"). */

const val QR_QUIET_ZONE_MODULES = 4

/** Diameter of a data dot in modules. */
const val QR_DOT_DIAMETER = 0.9f

/** Corner radius of the logo tile in tile sides. */
const val QR_TILE_CORNER = 0.22f

private const val FINDER_MODULES = 7
private const val PAD_MAX_PERCENT = 22

/** Empty cream around the logo tile. */
private const val TILE_GAP_MODULES = 1

/** Larger side of the drawn can in tile sides. */
private const val CAN_SHARE = 0.66f

/** Canvas of `brand_mark` and the horizontal bounds of its paths inside it, in viewport units. */
private const val MARK_CANVAS_HEIGHT = 552f
private const val MARK_DRAWN_LEFT = 10.17f
private const val MARK_DRAWN_RIGHT = 407.16f

/** A square of modules: [side] x [side] from [left], [top]. */
data class QrArea(val left: Int, val top: Int, val side: Int) {
    fun contains(x: Int, y: Int): Boolean = x in left until left + side && y in top until top + side
}

/** Start of a `brand_mark` view, [markHeight] high, that puts the center of the drawn mark on [line]. */
fun railMarkStart(line: Float, markHeight: Float): Float =
    line - (MARK_DRAWN_LEFT + MARK_DRAWN_RIGHT) / 2 * markHeight / MARK_CANVAS_HEIGHT

/**
 * Where the QR of [text] lies on a square plate of [side] pixels, whole pixels per module: [scale] pixels
 * per module, the code from [origin] on both axes. Null when one pixel per module does not fit.
 */
data class QrPlate(val qr: QrGeometry, val scale: Int, val origin: Int) {
    /** The canvas of the can animation in plate pixels, its drawing centered on the logo tile. */
    fun can(): CanvasBounds {
        val bounds = canInSquare((qr.tile.side * scale).toFloat(), CAN_SHARE)
        return bounds.copy(left = bounds.left + origin + qr.tile.left * scale, top = bounds.top + origin + qr.tile.top * scale)
    }
}

fun qrPlate(text: String, side: Int): QrPlate? {
    val qr = qrGeometry(text)
    val scale = side / (qr.size + 2 * QR_QUIET_ZONE_MODULES)
    return if (scale < 1) null else QrPlate(qr, scale, (side - qr.size * scale) / 2)
}

/**
 * What is drawn of a QR of [size] x [size] modules without quiet zone: the three [finders] as frames,
 * the logo [tile] in the center inside the empty [pad], and a dot for every other dark module.
 */
class QrGeometry(val size: Int, private val dark: (Int, Int) -> Boolean) {
    val finders: List<QrArea> = (size - FINDER_MODULES).let { far ->
        listOf(QrArea(0, 0, FINDER_MODULES), QrArea(far, 0, FINDER_MODULES), QrArea(0, far, FINDER_MODULES))
    }

    /** Centered on whole modules (same parity as [size]), at most [PAD_MAX_PERCENT] of the code side. */
    val pad: QrArea = (size * PAD_MAX_PERCENT / 100).let { max ->
        val side = if ((size - max) % 2 == 0) max else max - 1
        QrArea((size - side) / 2, (size - side) / 2, side)
    }

    val tile: QrArea = QrArea(pad.left + TILE_GAP_MODULES, pad.top + TILE_GAP_MODULES, pad.side - 2 * TILE_GAP_MODULES)

    fun isDot(x: Int, y: Int): Boolean = dark(x, y) && !pad.contains(x, y) && finders.none { it.contains(x, y) }
}

/** The QR of [text] with error correction H: the pad hides modules, the code restores them. */
fun qrGeometry(text: String): QrGeometry {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.H).matrix
    return QrGeometry(matrix.width) { x, y -> matrix[x, y].toInt() == 1 }
}
