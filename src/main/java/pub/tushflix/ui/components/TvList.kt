package pub.tushflix.ui.components

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import pub.tushflix.R

/**
 * The one setup of a vertical list: [columns] = 1 is a list, more is a grid. The bottom padding is the
 * peek of the next row, and rows fade at the view edges, also while they scroll under that padding.
 * [holdFocusAtEnd] keeps DOWN on the last row; false where a control sits under the list.
 */
fun RecyclerView.setUpVerticalList(columns: Int = 1, holdFocusAtEnd: Boolean = true) {
    layoutManager = TvListLayoutManager(this, columns, holdFocusAtEnd)
    (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    updatePadding(bottom = resources.getDimensionPixelSize(R.dimen.list_peek))
    clipToPadding = false
    isVerticalFadingEdgeEnabled = false
    applyEdgeFade(FadeAxis.Vertical, atViewEdge = true)
}

/** True when a child spanning [childTop]..[childBottom] has no pixel between [start] and [end]. */
internal fun isFullyOutside(childTop: Int, childBottom: Int, start: Int, end: Int): Boolean =
    childBottom <= start || childTop >= end

/** Space kept visible above and below the focused child. */
internal data class FocusInsets(val top: Int, val bottom: Int)

/** The wanted insets, cut so that the child and both insets fit the viewport; the top one is served first. */
internal fun focusInsets(childHeight: Int, viewport: Int, top: Int, bottom: Int): FocusInsets {
    val room = (viewport - childHeight).coerceAtLeast(0)
    val fitTop = top.coerceAtMost(room)
    return FocusInsets(fitTop, bottom.coerceAtMost(room - fitTop))
}

/** Raises [extra] (start, end) so that a layout pass reaches the focused child outside the padded viewport. */
internal fun coverFocused(
    extra: IntArray,
    childTop: Int,
    childBottom: Int,
    height: Int,
    paddingTop: Int,
    paddingBottom: Int,
) {
    extra[0] = maxOf(extra[0], paddingTop - childTop)
    extra[1] = maxOf(extra[1], childBottom - (height - paddingBottom))
}

/** True when [position] of [count] items in rows of [columns] sits in the last row. */
internal fun isInLastRow(position: Int, count: Int, columns: Int): Boolean =
    position >= 0 && count > 0 && position / columns == (count - 1) / columns

/**
 * Keeps the focused child laid out while the list scrolls to it, else a layout pass drops it and
 * the focus leaves the list; keeps it clear of the top edge fade and above the bottom padding.
 * A child that is off screen is reached at once, so fast presses never leave the focus unseen.
 */
private class TvListLayoutManager(
    list: RecyclerView,
    columns: Int,
    private val holdFocusAtEnd: Boolean,
) : GridLayoutManager(list.context, columns) {

    private val above = list.resources.getDimensionPixelSize(R.dimen.list_fade_edge) +
        list.resources.getDimensionPixelSize(R.dimen.space_sm)

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean {
        val margin = (child.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        val insets = focusInsets(child.height, height - paddingTop - paddingBottom, above, margin)
        val grown = Rect(rect.left, rect.top - insets.top, rect.right, rect.bottom + insets.bottom)
        // The whole view, not the padded area: clipToPadding is off, so a row in the padding is seen.
        val unseen = isFullyOutside(child.top, child.bottom, 0, height)
        if (unseen) parent.stopScroll()
        return super.requestChildRectangleOnScreen(parent, child, grown, immediate || unseen, focusedChildVisible)
    }

    /** DOWN from the last row stays: else the focus search leaves for a neighbour, for example the folder pane. */
    override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
        if (holdFocusAtEnd && direction == View.FOCUS_DOWN) {
            val item = findContainingItemView(focused)
            if (item != null && isInLastRow(getPosition(item), itemCount, spanCount)) return focused
        }
        return super.onInterceptFocusSearch(focused, direction)
    }

    override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
        super.calculateExtraLayoutSpace(state, extraLayoutSpace)
        val focused = focusedChild ?: return
        coverFocused(
            extraLayoutSpace,
            getDecoratedTop(focused),
            getDecoratedBottom(focused),
            height,
            paddingTop,
            paddingBottom,
        )
    }
}
