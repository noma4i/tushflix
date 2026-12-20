package pub.tushflix.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Picture
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import kotlinx.coroutines.CoroutineScope
import pub.tushflix.ui.components.FocusDelay

/**
 * Tab selection of a tab row (spec 07-ui-redesign W7.2): a focus waits [debounceMs] of rest and
 * applies only the last tab of a fast pass; a click applies at once and drops the pending focus.
 */
class TabSwitch<T>(
    scope: CoroutineScope,
    debounceMs: Long,
    private val apply: (T) -> Unit,
) {
    private val delay = FocusDelay<T>(scope, debounceMs, {}, apply)

    fun focus(tab: T) = delay.focus(tab)

    fun click(tab: T) {
        delay.cancel()
        apply(tab)
    }

    fun cancel() = delay.cancel()

    companion object {
        const val DEBOUNCE_MS = 250L
        const val FADE_IN_MS = 180L
    }
}

/**
 * Crossfade of a grid on a source switch (spec 07-ui-redesign W0.5b): the shown cards go into a
 * snapshot drawn over the grid, [swap] changes the data under it, the snapshot fades 1 -> 0 while
 * the grid stays at alpha 1. Without stored rows the snapshot stays until [ready] or
 * [FirstFrameGate.TIMEOUT_MS]. One snapshot lives at a time; a new switch replaces it.
 */
class SnapshotCrossfade {
    private class Live(
        val view: View,
        val bitmap: Bitmap,
        val drawable: BitmapDrawable,
        val gate: FirstFrameGate,
        var animator: ValueAnimator? = null,
    )

    private val handler = Handler(Looper.getMainLooper())
    private var live: Live? = null
    private val timeout = Runnable { live?.let(::fade) }

    fun swap(view: View, swap: () -> Unit) {
        drop()
        if (view.width <= 0 || view.height <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            swap()
            return
        }
        // A software canvas rejects hardware bitmaps (Coil posters); a Picture records any bitmap.
        val picture = Picture()
        view.draw(picture.beginRecording(view.width, view.height))
        picture.endRecording()
        val bitmap = Bitmap.createBitmap(picture)
        val drawable = BitmapDrawable(view.resources, bitmap).apply { setBounds(0, 0, view.width, view.height) }
        val gate = FirstFrameGate(SystemClock::uptimeMillis).apply { start() }
        view.overlay.add(drawable)
        live = Live(view, bitmap, drawable, gate)
        swap()
        handler.postDelayed(timeout, FirstFrameGate.TIMEOUT_MS)
    }

    /** The new source has its first delivery bound: the snapshot starts to fade. */
    fun ready() {
        live?.let(::fade)
    }

    /** Removes the snapshot and frees its bitmap; safe to call at any time. */
    fun drop() {
        handler.removeCallbacks(timeout)
        val current = live ?: return
        live = null
        current.animator?.apply {
            removeAllListeners()
            removeAllUpdateListeners()
            cancel()
        }
        current.view.overlay.remove(current.drawable)
        current.bitmap.recycle()
    }

    private fun fade(current: Live) {
        current.gate.ready()
        handler.removeCallbacks(timeout)
        if (current.animator != null) return
        current.animator = ValueAnimator.ofInt(OPAQUE, 0).apply {
            duration = TabSwitch.FADE_IN_MS
            addUpdateListener { current.drawable.alpha = it.animatedValue as Int }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = drop()
            })
            start()
        }
    }

    private companion object {
        const val OPAQUE = 255
    }
}
