package pub.tushflix.ui.components

import android.view.View
import androidx.leanback.widget.HorizontalGridView
import pub.tushflix.R

/** Scroll axes of a container that continues past a screen edge (spec 07 W0.2). */
enum class FadeAxis { Vertical, Horizontal, Both }

/**
 * The one edge rule for every scroll container (W0.4): content that continues past an edge ends in a
 * light fade of `list_fade_edge`. Layouts get the same by `fadingEdgeLength="@dimen/list_fade_edge"` with
 * `requiresFadingEdge`; code-built containers and leanback grids call this. A call replaces the earlier axis.
 */
fun View.applyEdgeFade(axis: FadeAxis) {
    val length = resources.getDimensionPixelSize(R.dimen.list_fade_edge)
    val vertical = axis != FadeAxis.Horizontal
    val horizontal = axis != FadeAxis.Vertical
    isVerticalFadingEdgeEnabled = vertical
    setFadingEdgeLength(length)
    if (this is HorizontalGridView) {
        // Leanback draws the horizontal fade itself, only while a card is cut at that edge.
        isHorizontalFadingEdgeEnabled = false
        setFadingLeftEdge(horizontal)
        setFadingRightEdge(horizontal)
        setFadingLeftEdgeLength(length)
        setFadingRightEdgeLength(length)
    } else {
        isHorizontalFadingEdgeEnabled = horizontal
    }
}
