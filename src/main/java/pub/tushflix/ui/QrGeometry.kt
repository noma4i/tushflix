package pub.tushflix.ui

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Pure module geometry of the branded QR (spec 12 P3, "QR look"). */

const val QR_QUIET_ZONE_MODULES = 4

/** Diameter of a data dot in modules. */
const val QR_DOT_DIAMETER = 0.9f

private const val FINDER_MODULES = 7
private const val PAD_MAX_PERCENT = 22

/** A square of modules: [side] x [side] from [left], [top]. */
data class QrArea(val left: Int, val top: Int, val side: Int) {
    fun contains(x: Int, y: Int): Boolean = x in left until left + side && y in top until top + side
}

/**
 * What is drawn of a QR of [size] x [size] modules without quiet zone: the three [finders] as frames,
 * the logo [pad] in the center, and a dot for every other dark module.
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

    fun isDot(x: Int, y: Int): Boolean = dark(x, y) && !pad.contains(x, y) && finders.none { it.contains(x, y) }
}

/** The QR of [text] with error correction H: the pad hides modules, the code restores them. */
fun qrGeometry(text: String): QrGeometry {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.H).matrix
    return QrGeometry(matrix.width) { x, y -> matrix[x, y].toInt() == 1 }
}
