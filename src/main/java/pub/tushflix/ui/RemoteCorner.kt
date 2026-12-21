package pub.tushflix.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.remote.RemoteState
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle

private const val FADE_MS = 180L
private const val CONNECTED_MS = 1_500L

/**
 * The phone remote of Home: the small QR or phone icon under the brand corner and the large QR
 * overlay. The badge is focusable only while the focus is on it, so no focus search lands there.
 */
internal class RemoteCorner(
    private val activity: RootActivity,
    private val rows: () -> HomeRowsFragment?,
) {
    private val link = (activity.application as TushflixApp).remote
    private val smallQr: ImageView = activity.findViewById(R.id.remote_qr)
    private val smallFrame: View = activity.findViewById(R.id.remote_qr_frame)
    private val phone: View = addPhonePill(activity.findViewById(R.id.remote_corner))
    private val overlay: View = activity.findViewById(R.id.remote_overlay)
    private val hint: TextView = activity.findViewById(R.id.remote_overlay_hint)
    private val largeFrame: View = activity.findViewById(R.id.remote_overlay_frame)
    private val largeQr: ImageView = activity.findViewById(R.id.remote_overlay_qr)
    private val button: View = activity.findViewById(R.id.remote_overlay_disconnect)

    private var state: RemoteState = RemoteState.Off
    private var smallUrl: String? = null
    private var smallJob: Job? = null
    private var largeJob: Job? = null
    private var closeJob: Job? = null
    private var confirm: AlertDialog? = null
    private var overlayOpen = false
    private var fewestPhones = 0

    init {
        listOf(smallFrame, phone).forEach { view ->
            view.setOnClickListener { open() }
            // A click listener alone makes a view focusable.
            view.isFocusable = false
            view.setOnFocusChangeListener { _, focused -> if (!focused) view.isFocusable = false }
        }
        button.setOnClickListener { askDisconnect() }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) { link.state.collect(::render) }
        }
    }

    /** True when the key belongs to the badge or the overlay. */
    fun handleKey(event: KeyEvent): Boolean {
        val keyCode = backKeyCode(event.keyCode)
        val down = event.action == KeyEvent.ACTION_DOWN
        if (overlayOpen) {
            when (overlayKey(keyCode, largeFrame.isFocused)) {
                // On release, so the release of the same press does not reach Home.
                OverlayKey.CLOSE -> if (!down) close()
                OverlayKey.FOCUS_QR -> if (down) largeFrame.requestFocus()
                OverlayKey.FOCUS_BUTTON -> if (down) button.requestFocus()
                OverlayKey.CONSUME -> Unit
                OverlayKey.PASS -> return false
            }
            return true
        }
        if (!down) return false
        val focused = smallFrame.isFocused || phone.isFocused
        val move = badgeMove(keyCode, badge() != null, focused, rows()?.isOnFirstRow() == true)
        when (move) {
            BadgeMove.ENTER -> badge()?.let(::focus)
            BadgeMove.LEAVE -> rows()?.restoreFocus()
            BadgeMove.STAY -> Unit
            BadgeMove.PASS -> return false
        }
        return true
    }

    private fun badge(): View? = when (remoteBadge(state)) {
        RemoteBadge.NONE -> null
        RemoteBadge.QR -> smallFrame
        RemoteBadge.PHONE -> phone
    }

    private fun focus(view: View) {
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.requestFocus()
    }

    private fun render(next: RemoteState) {
        state = next
        val shown = badge()
        val hadFocus = smallFrame.isFocused || phone.isFocused
        if (shown === smallFrame) loadSmall((next as RemoteState.Ready).qrUrl)
        listOf(smallFrame, phone).forEach { fade(it, it === shown) }
        if (hadFocus && shown?.isFocused != true) {
            if (shown != null) focus(shown) else rows()?.restoreFocus()
        }
        if (overlayOpen) updateOverlay(next)
    }

    private fun loadSmall(url: String) {
        if (url == smallUrl) return
        smallUrl = url
        smallJob?.cancel()
        smallJob = activity.lifecycleScope.launch {
            smallQr.setImageDrawable(drawable(url, smallQr.layoutParams.width))
        }
    }

    private suspend fun drawable(url: String, side: Int): BitmapDrawable? {
        val dark = ContextCompat.getColor(activity, R.color.tushflix_background)
        val light = ContextCompat.getColor(activity, R.color.tushflix_brand_cream)
        val bitmap = withContext(Dispatchers.Default) {
            qrImage(url, side, dark, light)?.let {
                Bitmap.createBitmap(it.pixels, it.side, it.side, Bitmap.Config.ARGB_8888)
            }
        } ?: return null
        return BitmapDrawable(activity.resources, bitmap).apply { isFilterBitmap = false }
    }

    private fun open() {
        val ready = state as? RemoteState.Ready ?: return
        overlayOpen = true
        fewestPhones = ready.phones
        hint.setText(R.string.remote_hint)
        fade(overlay, true)
        largeFrame.requestFocus()
        largeJob?.cancel()
        largeJob = activity.lifecycleScope.launch {
            largeQr.setImageDrawable(drawable(ready.qrUrl, largeQr.layoutParams.width))
        }
    }

    private fun updateOverlay(next: RemoteState) {
        if (next == RemoteState.Off) close()
        // Nothing closes under the question: a phone that paired is noticed when it goes away.
        if (next !is RemoteState.Ready || closeJob != null || confirm?.isShowing == true) return
        if (next.phones <= fewestPhones) {
            fewestPhones = next.phones
            return
        }
        hint.setText(R.string.remote_connected)
        closeJob = activity.lifecycleScope.launch {
            delay(CONNECTED_MS)
            close()
        }
    }

    private fun close() {
        if (!overlayOpen) return
        leaveOverlay()
        badge()?.let(::focus) ?: rows()?.restoreFocus()
    }

    private fun leaveOverlay() {
        overlayOpen = false
        closeJob?.cancel()
        closeJob = null
        largeJob?.cancel()
        fade(overlay, false) { largeQr.setImageDrawable(null) }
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
            title = R.string.remote_disconnect_title,
            onConfirm = ::disconnect,
        )
        confirm = dialog
        dialog.setOnDismissListener { if (overlayOpen) updateOverlay(state) }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun disconnect() {
        leaveOverlay()
        // The state turns Off on the link thread: the focus goes to the cards now.
        rows()?.restoreFocus()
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

    private fun addPhonePill(parent: ViewGroup): View {
        val pill = Pill()
        val view = pill.create(parent)
        val label = activity.getString(R.string.remote_phone_description)
        pill.bind(view, PillModel("remote", R.drawable.ic_remote_phone, label, style = PillStyle.ICON))
        view.updateLayoutParams<FrameLayout.LayoutParams> {
            marginEnd = 0
            gravity = Gravity.END
        }
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.visibility = View.INVISIBLE
        parent.addView(view)
        return view
    }
}
