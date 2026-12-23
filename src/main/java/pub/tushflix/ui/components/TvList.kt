package pub.tushflix.ui.components

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorRes
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import pub.tushflix.R

/**
 * The one setup of a vertical list: [columns] = 1 is a list, more is a grid. The bottom padding is the
 * peek of the next row, and rows fade at the view edges, also while they scroll under that padding.
 * [holdFocusAtEnd] keeps DOWN on the last row; false where a control sits under the list.
 * [surface] is the colour under the list, for [applyEdgeFade].
 * [isFullWidth] names the positions that take a whole row: section headers of section_header_height.
 */
fun RecyclerView.setUpVerticalList(
    columns: Int = 1,
    holdFocusAtEnd: Boolean = true,
    @ColorRes surface: Int = R.color.tushflix_background,
    isFullWidth: ((Int) -> Boolean)? = null,
) {
    layoutManager = TvListLayoutManager(this, columns, holdFocusAtEnd, isFullWidth)
    (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    updatePadding(bottom = resources.getDimensionPixelSize(R.dimen.list_peek))
    clipToPadding = false
    isVerticalFadingEdgeEnabled = false
    applyEdgeFade(FadeAxis.Vertical, atViewEdge = true, surface = surface)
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

/** The grid row of [position] in rows of [columns]; a full width position takes a row of its own. */
internal fun gridRow(position: Int, columns: Int, isFullWidth: ((Int) -> Boolean)?): Int {
    if (isFullWidth == null) return position / columns
    var row = 0
    var used = 0
    for (index in 0..position) {
        val span = if (isFullWidth(index)) columns else 1
        if (used + span > columns) {
            row++
            used = 0
        }
        used += span
    }
    return row
}

/** True when [position] of [count] items in rows of [columns] sits in the last row. */
internal fun isInLastRow(position: Int, count: Int, columns: Int, isFullWidth: ((Int) -> Boolean)? = null): Boolean =
    position >= 0 && count > 0 && gridRow(position, columns, isFullWidth) == gridRow(count - 1, columns, isFullWidth)

/** True when the row right above [position] is a full width one. */
internal fun isUnderFullWidth(position: Int, columns: Int, isFullWidth: (Int) -> Boolean): Boolean {
    if (position < 0 || isFullWidth(position)) return false
    val row = gridRow(position, columns, isFullWidth)
    var first = position
    while (first > 0 && gridRow(first - 1, columns, isFullWidth) == row) first--
    return first > 0 && isFullWidth(first - 1)
}

/** The position after the last card of the row of the card at [position]. */
private fun endOfRow(position: Int, count: Int, columns: Int, isFullWidth: (Int) -> Boolean): Int {
    var first = position
    while (first > 0 && !isFullWidth(first - 1)) first--
    var end = position - (position - first) % columns
    val limit = minOf(end + columns, count)
    while (end < limit && !isFullWidth(end)) end++
    return end
}

/** True when the row right below the card at [position] is a full width one. */
internal fun isOverFullWidth(position: Int, count: Int, columns: Int, isFullWidth: (Int) -> Boolean): Boolean {
    if (position !in 0 until count || isFullWidth(position)) return false
    val end = endOfRow(position, count, columns, isFullWidth)
    return end < count && isFullWidth(end)
}

/**
 * The card DOWN ([down]) or UP reaches from the card at [position]: in the nearest row of cards in that
 * direction, the same column, or the last card of a shorter row. Null when there is no such row.
 */
internal fun cardInNextRow(
    position: Int,
    down: Boolean,
    count: Int,
    columns: Int,
    isFullWidth: (Int) -> Boolean,
): Int? {
    if (position !in 0 until count || isFullWidth(position)) return null
    var first = position
    while (first > 0 && !isFullWidth(first - 1)) first--
    val column = (position - first) % columns
    val step = if (down) 1 else -1
    var near = if (down) endOfRow(position, count, columns, isFullWidth) else position - column - 1
    while (near in 0 until count && isFullWidth(near)) near += step
    if (near !in 0 until count) return null
    val end = endOfRow(near, count, columns, isFullWidth)
    var start = near
    if (!down) {
        while (start > 0 && !isFullWidth(start - 1)) start--
        start = near - (near - start) % columns
    }
    return minOf(start + column, end - 1)
}

/**
 * Keeps the focused child laid out while the list scrolls to it, else a layout pass drops it and
 * the focus leaves the list; keeps it clear of the top edge fade and above the bottom padding.
 * A child that is off screen is reached at once, so fast presses never leave the focus unseen.
 */
private class TvListLayoutManager(
    list: RecyclerView,
    columns: Int,
    private val holdFocusAtEnd: Boolean,
    private val isFullWidth: ((Int) -> Boolean)?,
) : GridLayoutManager(list.context, columns) {

    private val above = list.resources.getDimensionPixelSize(R.dimen.list_fade_edge) +
        list.resources.getDimensionPixelSize(R.dimen.space_sm)
    private val headerHeight = list.resources.getDimensionPixelSize(R.dimen.section_header_height)

    init {
        // No span cache: a swapped adapter would keep the rows of the old one.
        if (isFullWidth != null) {
            spanSizeLookup = object : SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (isFullWidth.invoke(position)) spanCount else 1
            }
        }
    }

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean {
        val margins = child.layoutParams as ViewGroup.MarginLayoutParams
        // The header over the row of the child comes into view with it.
        val header = if (isFullWidth != null && isUnderFullWidth(getPosition(child), spanCount, isFullWidth)) {
            headerHeight + margins.topMargin
        } else {
            0
        }
        // So does the header under it, which shows that the list goes on.
        val footer = if (isFullWidth != null && isOverFullWidth(getPosition(child), itemCount, spanCount, isFullWidth)) {
            headerHeight
        } else {
            0
        }
        val insets = focusInsets(
            child.height,
            height - paddingTop - paddingBottom,
            above + header,
            margins.bottomMargin + footer,
        )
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
            if (item != null && isInLastRow(getPosition(item), itemCount, spanCount, isFullWidth)) return focused
        }
        return targetAcrossRows(focused, direction)?.let(::findViewByPosition)
            ?: super.onInterceptFocusSearch(focused, direction)
    }

    /** The super call lays out the next rows; its own pick is wrong around a full width row. */
    override fun onFocusSearchFailed(
        focused: View,
        focusDirection: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State,
    ): View? {
        val target = targetAcrossRows(focused, focusDirection)
        val found = super.onFocusSearchFailed(focused, focusDirection, recycler, state)
        return target?.let(::findViewByPosition) ?: found
    }

    /** The position DOWN or UP must reach; null in a list without full width rows. */
    private fun targetAcrossRows(focused: View, direction: Int): Int? {
        if (isFullWidth == null || (direction != View.FOCUS_DOWN && direction != View.FOCUS_UP)) return null
        val item = findContainingItemView(focused) ?: return null
        return cardInNextRow(getPosition(item), direction == View.FOCUS_DOWN, itemCount, spanCount, isFullWidth)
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
