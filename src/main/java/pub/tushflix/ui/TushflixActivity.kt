package pub.tushflix.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.fragment.app.FragmentActivity

/**
 * Base activity: ESCAPE goes through the same path as BACK on every screen. A screen that binds
 * stored content asynchronously opts into the first-frame gate: [holdFirstFrame] after
 * `setContentView`, [contentReady] once the first delivery is bound.
 */
open class TushflixActivity : FragmentActivity() {
    private val gate = FirstFrameGate(SystemClock::uptimeMillis)
    private val handler = Handler(Looper.getMainLooper())
    private var gateView: View? = null
    private val preDraw = ViewTreeObserver.OnPreDrawListener { !gate.holds() }
    private val timeout = Runnable { releaseGate() }

    /** Holds the first frame until [contentReady] or [FirstFrameGate.TIMEOUT_MS]; no effect after the first frame. */
    protected fun holdFirstFrame() {
        val content = findViewById<View>(android.R.id.content)
        if (gateView != null || !content.viewTreeObserver.isAlive) return
        gate.start()
        gateView = content
        content.viewTreeObserver.addOnPreDrawListener(preDraw)
        handler.postDelayed(timeout, FirstFrameGate.TIMEOUT_MS)
    }

    /** The first delivery is bound (cards, placeholders or the empty text): the first frame may draw. */
    protected fun contentReady() {
        gate.ready()
        releaseGate()
    }

    private fun releaseGate() {
        handler.removeCallbacks(timeout)
        val content = gateView ?: return
        gateView = null
        if (content.viewTreeObserver.isAlive) content.viewTreeObserver.removeOnPreDrawListener(preDraw)
        content.invalidate()
    }

    override fun onDestroy() {
        releaseGate()
        super.onDestroy()
    }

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
