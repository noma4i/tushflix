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

/** Height of the drawn brand mark in tile sides. Its width is smaller than its height. */
private const val MARK_SHARE = 0.66f

/** Canvas of `brand_mark` and the bounds of its paths inside it, in viewport units. */
private const val MARK_CANVAS_WIDTH = 423f
private const val MARK_CANVAS_HEIGHT = 552f
private const val MARK_DRAWN_LEFT = 10.17f
private const val MARK_DRAWN_TOP = 12f
private const val MARK_DRAWN_RIGHT = 407.16f
private const val MARK_DRAWN_BOTTOM = 540.75f

/** A square of modules: [side] x [side] from [left], [top]. */
data class QrArea(val left: Int, val top: Int, val side: Int) {
    fun contains(x: Int, y: Int): Boolean = x in left until left + side && y in top until top + side
}

/** Bounds for the `brand_mark` canvas, from the top left corner of the tile. */
data class QrMark(val left: Float, val top: Float, val width: Float, val height: Float)

/** Places the mark so that its drawn bounds, not its canvas, are centered in a tile of [tileSide]. */
fun qrMark(tileSide: Float): QrMark {
    val unit = tileSide * MARK_SHARE / (MARK_DRAWN_BOTTOM - MARK_DRAWN_TOP)
    return QrMark(
        left = tileSide / 2 - (MARK_DRAWN_LEFT + MARK_DRAWN_RIGHT) / 2 * unit,
        top = tileSide / 2 - (MARK_DRAWN_TOP + MARK_DRAWN_BOTTOM) / 2 * unit,
        width = MARK_CANVAS_WIDTH * unit,
        height = MARK_CANVAS_HEIGHT * unit,
    )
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
