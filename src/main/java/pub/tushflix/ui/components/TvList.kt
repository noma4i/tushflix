package pub.tushflix.ui.components

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import pub.tushflix.R

/** The one setup of a vertical list: [columns] = 1 is a list, more is a grid. */
fun RecyclerView.setUpVerticalList(columns: Int = 1) {
    layoutManager = TvListLayoutManager(this, columns)
    (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
}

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

/**
 * Keeps the focused child laid out while the list scrolls to it, else a layout pass drops it and
 * the focus leaves the list; keeps it clear of the edge fade and shows a peek of the next row.
 */
private class TvListLayoutManager(list: RecyclerView, columns: Int) : GridLayoutManager(list.context, columns) {

    private val above = list.resources.getDimensionPixelSize(R.dimen.list_fade_edge) +
        list.resources.getDimensionPixelSize(R.dimen.space_sm)
    private val peek = list.resources.getDimensionPixelSize(R.dimen.list_peek)

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean {
        val margin = (child.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        val insets = focusInsets(child.height, height - paddingTop - paddingBottom, above, margin + peek)
        val grown = Rect(rect.left, rect.top - insets.top, rect.right, rect.bottom + insets.bottom)
        return super.requestChildRectangleOnScreen(parent, child, grown, immediate, focusedChildVisible)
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
