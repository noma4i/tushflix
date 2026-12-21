package pub.tushflix.ui.components

import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.roundToInt

/** Time of a full fade of a message or overlay (spec 07 W7.3). */
internal const val FADE_MS = 150L

/**
 * One fade run from the alpha [from] to [to]. The view is VISIBLE during the run; [hideAtEnd] takes it
 * out after a fade out.
 */
internal data class FadePlan(val from: Float, val to: Float, val durationMs: Long, val hideAtEnd: Boolean)

/**
 * The run that brings a view to [visible], null when it is already there. [shown] = the view is VISIBLE
 * now, with [alpha]. A request in the middle of the opposite run continues from the current alpha, so
 * fast on/off/on never leaves a hidden or half transparent view.
 */
internal fun fadePlan(visible: Boolean, shown: Boolean, alpha: Float, fullMs: Long = FADE_MS): FadePlan? {
    if (visible && shown && alpha >= 1f) return null
    if (!visible && !shown) return null
    val from = if (shown) alpha else 0f
    val to = if (visible) 1f else 0f
    return FadePlan(from, to, (fullMs * abs(to - from)).roundToInt().toLong(), hideAtEnd = !visible)
}

/** Shows or hides a message or overlay with a fade; [hidden] is the visibility it ends in when hidden. */
fun View.fadeVisible(visible: Boolean, hidden: Int = View.GONE, fullMs: Long = FADE_MS) {
    val plan = fadePlan(visible, visibility == View.VISIBLE, alpha, fullMs)
    animate().cancel()
    if (plan == null) {
        if (!visible) visibility = hidden
        return
    }
    alpha = plan.from
    visibility = View.VISIBLE
    animate().alpha(plan.to).setDuration(plan.durationMs).setUpdateListener(null)
        .withEndAction {
            if (plan.hideAtEnd) {
                visibility = hidden
                alpha = 1f
            }
        }
        .start()
}

/**
 * [fadeVisible] for a block inside a vertical layout: its height follows the alpha, so the rows under it
 * move without a jump. Before the parent has a width (screen opening) the block takes its state at once.
 */
fun View.expandVisible(visible: Boolean) {
    val parentWidth = (parent as? View)?.width ?: 0
    if (parentWidth == 0) {
        animate().cancel()
        alpha = 1f
        visibility = if (visible) View.VISIBLE else View.GONE
        return
    }
    val plan = fadePlan(visible, visibility == View.VISIBLE, alpha) ?: return
    animate().cancel()
    val params = layoutParams
    val margins = params as? ViewGroup.MarginLayoutParams
    val width = parentWidth - (margins?.let { it.leftMargin + it.rightMargin } ?: 0)
    measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
    )
    val fullHeight = measuredHeight
    // The tag keeps the resting bottom margin across a reversed run.
    val bottom = tag as? Int ?: margins?.bottomMargin ?: 0
    tag = bottom
    fun apply(fraction: Float) {
        params.height = (fullHeight * fraction).roundToInt()
        margins?.bottomMargin = (bottom * fraction).roundToInt()
        layoutParams = params
    }
    alpha = plan.from
    apply(plan.from)
    visibility = View.VISIBLE
    animate().alpha(plan.to).setDuration(plan.durationMs)
        .setUpdateListener { apply(alpha) }
        .withEndAction {
            animate().setUpdateListener(null)
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT
            margins?.bottomMargin = bottom
            layoutParams = params
            if (plan.hideAtEnd) {
                visibility = View.GONE
                alpha = 1f
            }
        }
        .start()
}
