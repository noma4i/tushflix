package pub.tushflix.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout

private const val TURN_MS = 1_000L

/** The dim and the red ring of a wait after the first picture (W4.7.14). The ring turns only while it is seen. */
class PlayerRingView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    private var turn: ObjectAnimator? = null

    override fun onFinishInflate() {
        super.onFinishInflate()
        turn = ObjectAnimator.ofFloat(getChildAt(0), View.ROTATION, 0f, 360f).apply {
            duration = TURN_MS
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncTurn()
    }

    /** A stopped activity hides its window. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncTurn()
    }

    private fun syncTurn() {
        val animator = turn ?: return
        if (!isShown || windowVisibility != VISIBLE) animator.cancel() else if (!animator.isStarted) animator.start()
    }
}
