package pub.tushflix.ui

import android.view.KeyEvent
import androidx.fragment.app.FragmentActivity

/** Base activity: ESCAPE goes through the same path as BACK on every screen. */
open class TushflixActivity : FragmentActivity() {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(event)
        val back = KeyEvent(
            event.downTime,
            event.eventTime,
            event.action,
            backKeyCode(event.keyCode),
            event.repeatCount,
            event.metaState,
            event.deviceId,
            event.scanCode,
            event.flags,
            event.source,
        )
        return dispatchKeyEvent(back)
    }
}

internal fun backKeyCode(keyCode: Int): Int =
    if (keyCode == KeyEvent.KEYCODE_ESCAPE) KeyEvent.KEYCODE_BACK else keyCode
