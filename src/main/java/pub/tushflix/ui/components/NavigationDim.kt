package pub.tushflix.ui.components

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.RecyclerView

/**
 * Timing state of the navigation dim (spec 11 C7). A move is part of a run when it comes less than
 * [RUN_GAP_MS] after the previous move. The dim starts on the 2nd move of a run and ends [HOLD_MS]
 * after the last move; leaving the container ends it at once. Pure: the caller passes the clock reading.
 */
class DimClock {
    private var lastMoveMs = NEVER
    private var inRun = false

    fun onMove(nowMs: Long) {
        inRun = lastMoveMs != NEVER && nowMs - lastMoveMs < RUN_GAP_MS
        lastMoveMs = nowMs
    }

    fun onLeave() {
        lastMoveMs = NEVER
        inRun = false
    }

    fun isDimmed(nowMs: Long): Boolean = inRun && nowMs - lastMoveMs < HOLD_MS

    /** Milliseconds until the dim ends, 0 when it is not active. */
    fun remainingMs(nowMs: Long): Long = if (isDimmed(nowMs)) HOLD_MS - (nowMs - lastMoveMs) else 0L

    companion object {
        const val RUN_GAP_MS = 600L
        const val HOLD_MS = 500L
        private const val NEVER = Long.MIN_VALUE
    }
}

/**
 * Dims the cards of a grid, a row or the home rows while focus moves inside them (spec 11 C7).
 * Cards = the children of every innermost RecyclerView under the attached view. One level value
 * (1.0 .. [DIM_ALPHA]) drives every card, so a card bound or recycled during the dim gets the current
 * level on the next layout pass.
 */
class NavigationDim private constructor(private val root: View) {
    private val clock = DimClock()
    private var level = 1f
    private var targetLevel = 1f
    private var animator: ValueAnimator? = null

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { oldFocus, newFocus ->
        val inside = newFocus != null && newFocus.isInside(root)
        when {
            !inside -> restoreNow()
            oldFocus != null && oldFocus.isInside(root) -> moved()
            else -> apply()
        }
    }
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { apply() }
    private val restoreCheck = Runnable { checkRestore() }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = observe()
        override fun onViewDetachedFromWindow(v: View) = unobserve()
    }
    private var observer: ViewTreeObserver? = null

    init {
        root.addOnAttachStateChangeListener(attachListener)
        if (root.isAttachedToWindow) observe()
    }

    /** Stops the dim and puts every card back to full alpha. */
    fun detach() {
        root.removeOnAttachStateChangeListener(attachListener)
        unobserve()
        restoreNow()
    }

    private fun observe() {
        val next = root.viewTreeObserver
        observer = next
        next.addOnGlobalFocusChangeListener(focusListener)
        next.addOnGlobalLayoutListener(layoutListener)
    }

    private fun unobserve() {
        root.removeCallbacks(restoreCheck)
        animator?.cancel()
        animator = null
        level = 1f
        targetLevel = 1f
        clock.onLeave()
        observer?.takeIf { it.isAlive }?.let {
            it.removeOnGlobalFocusChangeListener(focusListener)
            it.removeOnGlobalLayoutListener(layoutListener)
        }
        observer = null
    }

    private fun moved() {
        val now = now()
        clock.onMove(now)
        if (!clock.isDimmed(now)) return
        root.removeCallbacks(restoreCheck)
        root.postDelayed(restoreCheck, DimClock.HOLD_MS)
        animateTo(DIM_ALPHA, DIM_MS, null)
    }

    private fun checkRestore() {
        val remaining = clock.remainingMs(now())
        if (remaining > 0) {
            root.postDelayed(restoreCheck, remaining)
        } else {
            animateTo(1f, RESTORE_MS, DecelerateInterpolator())
        }
    }

    private fun restoreNow() {
        clock.onLeave()
        root.removeCallbacks(restoreCheck)
        animator?.cancel()
        animator = null
        level = 1f
        targetLevel = 1f
        apply()
    }

    private fun animateTo(target: Float, durationMs: Long, easing: TimeInterpolator?) {
        if (targetLevel == target) return
        targetLevel = target
        animator?.cancel()
        animator = ValueAnimator.ofFloat(level, target).apply {
            duration = durationMs
            if (easing != null) interpolator = easing
            addUpdateListener {
                level = it.animatedValue as Float
                apply()
            }
            start()
        }
    }

    private fun apply() {
        forEachCard(root) { card -> card.alpha = if (level >= 1f || card.hasFocus()) 1f else level }
    }

    private fun now(): Long = android.os.SystemClock.uptimeMillis()

    private fun forEachCard(view: View, action: (View) -> Unit) {
        if (view !is ViewGroup) return
        if (view is RecyclerView && !view.hasNestedRecycler()) {
            for (i in 0 until view.childCount) action(view.getChildAt(i))
            return
        }
        for (i in 0 until view.childCount) forEachCard(view.getChildAt(i), action)
    }

    private fun View.isInside(ancestor: View): Boolean {
        var current: View? = this
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun ViewGroup.hasNestedRecycler(): Boolean {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is RecyclerView) return true
            if (child is ViewGroup && child.hasNestedRecycler()) return true
        }
        return false
    }

    companion object {
        const val DIM_ALPHA = 0.55f
        const val DIM_MS = 400L
        const val RESTORE_MS = 600L

        /** Dims the cards of a tile grid or row on a focus move; returns the handle to [detach]. */
        fun attach(recyclerView: RecyclerView): NavigationDim = NavigationDim(recyclerView)

        /** Same for the leanback home rows: [rows] is the fragment view that holds every row. */
        fun attachRows(rows: View): NavigationDim = NavigationDim(rows)
    }
}
