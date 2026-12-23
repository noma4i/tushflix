package pub.tushflix.ui

import android.graphics.drawable.BitmapDrawable
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.airbnb.lottie.LottieAnimationView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.remote.RemoteState
import kotlin.math.roundToInt

private const val FADE_MS = 180L
private const val CONNECTED_MS = 1_500L

/** The phone remote of Home: keeps the rail item up to date and owns the large QR overlay it opens. */
internal class RemoteOverlay(
    private val activity: RootActivity,
    private val rail: NavRail,
) {
    private val link = (activity.application as TushflixApp).remote
    private val overlay: View = activity.findViewById(R.id.remote_overlay)
    private val hint: TextView = activity.findViewById(R.id.remote_overlay_hint)
    private val largeFrame: View = activity.findViewById(R.id.remote_overlay_frame)
    private val largeQr: ImageView = activity.findViewById(R.id.remote_overlay_qr)
    private val code: View = activity.findViewById(R.id.remote_overlay_code)
    private val can: LottieAnimationView = activity.findViewById(R.id.remote_overlay_can)
    private val waiting: View = activity.findViewById(R.id.remote_overlay_waiting)
    private val button: View = activity.findViewById(R.id.remote_overlay_disconnect)

    private var state: RemoteState = RemoteState.Off
    private var shownUrl: String? = null
    private var largeJob: Job? = null
    private var closeJob: Job? = null
    private var confirm: AlertDialog? = null
    private val opened = MutableStateFlow(false)

    /** True while the large QR covers Home. */
    val isOpen: StateFlow<Boolean> get() = opened
    private var overlayOpen: Boolean
        get() = opened.value
        set(value) {
            opened.value = value
        }

    /** Null until the open overlay sees a connection. */
    private var fewestPhones: Int? = null

    /** The can animation is read at the first opening, not with Home (spec M4.2). */
    private var canLoaded = false

    init {
        rail.onRemote = ::open
        button.setOnClickListener { askDisconnect() }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                if (overlayOpen) link.setAwaited(true)
                try {
                    combine(link.enabled, link.state, ::Pair).collect { (on, next) -> render(on, next) }
                } finally {
                    can.pauseAnimation()
                    link.setAwaited(false)
                }
            }
        }
    }

    /** True when the key belongs to the overlay. */
    fun handleKey(event: KeyEvent): Boolean {
        if (!overlayOpen) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        when (overlayKey(backKeyCode(event.keyCode), largeFrame.isFocused)) {
            // On release, so the release of the same press does not reach Home.
            OverlayKey.CLOSE -> if (!down) close()
            OverlayKey.FOCUS_QR -> if (down) largeFrame.requestFocus()
            OverlayKey.FOCUS_BUTTON -> if (down) button.requestFocus()
            OverlayKey.CONSUME -> Unit
            OverlayKey.PASS -> return false
        }
        return true
    }

    private fun render(enabled: Boolean, next: RemoteState) {
        state = next
        rail.setRemote(enabled, remoteDot(next))
        if (!overlayOpen) return
        if (enabled) updateOverlay(next) else close()
    }

    private fun open() {
        overlayOpen = true
        link.setAwaited(true)
        fewestPhones = null
        shownUrl = null
        hint.setText(R.string.remote_hint)
        largeQr.setImageDrawable(null)
        if (!canLoaded) {
            canLoaded = true
            can.setAnimation(R.raw.tushflix_loading)
        }
        updateOverlay(state)
        fade(overlay, true)
        largeFrame.requestFocus()
    }

    private fun updateOverlay(next: RemoteState) {
        val ready = next as? RemoteState.Ready
        hint.isInvisible = ready == null
        if (ready != null) load(ready.qrUrl)
        showCode()
        if (ready == null) return
        // Nothing closes under the question: a phone that paired is noticed when it goes away.
        if (closeJob != null || confirm?.isShowing == true) return
        val fewest = fewestPhones
        if (fewest == null || ready.phones <= fewest) {
            fewestPhones = ready.phones
            return
        }
        hint.setText(R.string.remote_connected)
        closeJob = activity.lifecycleScope.launch {
            delay(CONNECTED_MS)
            close()
        }
    }

    private fun load(url: String) {
        if (url == shownUrl) return
        shownUrl = url
        largeJob?.cancel()
        largeQr.setImageDrawable(null)
        largeJob = activity.lifecycleScope.launch {
            val side = largeQr.layoutParams.width
            val (plate, bitmap) = withContext(Dispatchers.Default) {
                qrPlate(url, side)?.let { it to qrBitmap(activity, it, side) }
            } ?: return@launch
            largeQr.setImageDrawable(BitmapDrawable(activity.resources, bitmap))
            placeCan(plate.can())
            showCode()
        }
    }

    /** [bounds] are pixels of the plate, which starts at the corner of the code view. */
    private fun placeCan(bounds: CanvasBounds) {
        can.layoutParams = can.layoutParams.apply {
            width = bounds.width.roundToInt()
            height = bounds.height.roundToInt()
        }
        can.translationX = bounds.left
        can.translationY = bounds.top
    }

    /** The ring spins until there is a connection and its code is drawn. */
    private fun showCode() {
        val drawn = state is RemoteState.Ready && largeQr.drawable != null
        waiting.isVisible = !drawn
        if (drawn) {
            fade(code, true)
        } else {
            code.animate().cancel()
            code.isInvisible = true
        }
        // The can runs only while the code is seen.
        val run = drawn && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (!run) can.pauseAnimation() else if (!can.isAnimating) can.playAnimation()
    }

    private fun close() {
        if (!overlayOpen) return
        leaveOverlay()
        if (!rail.focusRemote()) rail.focusHome()
    }

    private fun leaveOverlay() {
        overlayOpen = false
        link.setAwaited(false)
        closeJob?.cancel()
        closeJob = null
        largeJob?.cancel()
        fade(overlay, false) {
            can.cancelAnimation()
            largeQr.setImageDrawable(null)
        }
    }

    private fun askDisconnect() {
        if (!overlayOpen || confirm?.isShowing == true) return
        closeJob?.cancel()
        closeJob = null
        // The plate takes the focus now: cancel and BACK return there.
        largeFrame.requestFocus()
        // Home has a Leanback theme, the dialog brings the app theme.
        val themed = ContextThemeWrapper(activity, R.style.Theme_Tushflix)
        val dialog = confirmDisconnect(
            themed,
            R.string.remote_disconnect_confirm,
            title = activity.getString(R.string.remote_disconnect_title),
            onConfirm = ::disconnect,
        )
        confirm = dialog
        dialog.setOnDismissListener { if (overlayOpen) updateOverlay(state) }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun disconnect() {
        leaveOverlay()
        // The item leaves when the link thread has switched off: the focus goes to Home now.
        rail.focusHome()
        link.disable()
        Toast.makeText(activity, R.string.remote_disabled_toast, Toast.LENGTH_LONG).show()
    }

    private fun fade(view: View, show: Boolean, onHidden: () -> Unit = {}) {
        view.animate().cancel()
        if (show) {
            if (!view.isVisible) {
                view.alpha = 0f
                view.isVisible = true
            }
            view.animate().alpha(1f).setDuration(FADE_MS).withEndAction(null).start()
        } else if (view.isVisible) {
            view.animate().alpha(0f).setDuration(FADE_MS).withEndAction {
                view.visibility = View.INVISIBLE
                onHidden()
            }.start()
        }
    }
}
