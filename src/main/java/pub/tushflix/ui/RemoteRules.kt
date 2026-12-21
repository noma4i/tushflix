package pub.tushflix.ui

import android.view.KeyEvent
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import pub.tushflix.remote.RemoteState

/** Pure rules of the phone remote on Home (spec 12 P3). */

private const val QUIET_ZONE_MODULES = 4

/** What stands under the brand corner. */
enum class RemoteBadge { NONE, QR, PHONE }

fun remoteBadge(state: RemoteState): RemoteBadge = when {
    state !is RemoteState.Ready -> RemoteBadge.NONE
    state.phones > 0 -> RemoteBadge.PHONE
    else -> RemoteBadge.QR
}

/** ENTER = first row goes up to the badge, LEAVE = back to the card, STAY = key is swallowed. */
enum class BadgeMove { ENTER, LEAVE, STAY, PASS }

fun badgeMove(keyCode: Int, visible: Boolean, focused: Boolean, onFirstRow: Boolean): BadgeMove = when {
    focused -> when (keyCode) {
        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK -> BadgeMove.LEAVE
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> BadgeMove.STAY
        else -> BadgeMove.PASS
    }
    // Without a badge UP stays on the card, else the focus search jumps into the rail.
    onFirstRow && keyCode == KeyEvent.KEYCODE_DPAD_UP -> if (visible) BadgeMove.ENTER else BadgeMove.STAY
    else -> BadgeMove.PASS
}

/** PASS = the focused view or the system gets the key; CONSUME = it never reaches Home. */
enum class OverlayKey { CLOSE, FOCUS_QR, FOCUS_BUTTON, CONSUME, PASS }

fun overlayKey(keyCode: Int, qrFocused: Boolean): OverlayKey = when (keyCode) {
    KeyEvent.KEYCODE_BACK -> OverlayKey.CLOSE
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
        if (qrFocused) OverlayKey.CLOSE else OverlayKey.PASS
    KeyEvent.KEYCODE_DPAD_UP -> OverlayKey.FOCUS_QR
    KeyEvent.KEYCODE_DPAD_DOWN -> OverlayKey.FOCUS_BUTTON
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> OverlayKey.PASS
    else -> OverlayKey.CONSUME
}

/** A QR picture: [side] x [side] pixels, each module [scale] x [scale] pixels. */
class QrImage(val side: Int, val scale: Int, val pixels: IntArray)

/**
 * The QR of [text] with its quiet zone, the largest whole-pixel size inside [maxSide];
 * null when one pixel per module does not fit.
 */
fun qrImage(text: String, maxSide: Int, dark: Int, light: Int): QrImage? {
    // Size 0 asks for one cell per module.
    val matrix = QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        0,
        0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to QUIET_ZONE_MODULES),
    )
    val scale = maxSide / matrix.width
    if (scale < 1) return null
    val side = matrix.width * scale
    val pixels = IntArray(side * side) { if (matrix[it % side / scale, it / side / scale]) dark else light }
    return QrImage(side, scale, pixels)
}
