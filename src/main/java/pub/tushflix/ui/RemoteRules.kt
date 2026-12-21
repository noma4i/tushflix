package pub.tushflix.ui

import android.view.KeyEvent
import pub.tushflix.remote.RemoteState

/** Pure rules of the phone remote (spec 12 P3). */

/** A connected phone puts the accent dot on the rail item. */
fun remoteDot(state: RemoteState): Boolean = state is RemoteState.Ready && state.phones > 0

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
