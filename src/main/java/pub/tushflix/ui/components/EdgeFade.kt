package pub.tushflix.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.View
import androidx.leanback.widget.BaseGridView
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.R

/** Scroll axes of a container that continues past a screen edge (spec 07 W0.2). */
enum class FadeAxis { Vertical, Horizontal, Both }

/**
 * The one edge rule for every scroll container (W0.4): content that continues past an edge ends in a
 * light fade of `list_fade_edge`. Layouts get the same by `fadingEdgeLength="@dimen/list_fade_edge"` with
 * `requiresFadingEdge`; code-built containers and leanback grids call this. A call replaces the earlier axis.
 *
 * A leanback grid never draws the platform fading edge: its layout manager reports no scroll range, so
 * `View.getRightFadingEdgeStrength` and its siblings return 0. A grid gets [GridEdgeFade] instead, which
 * fades the view edge itself (not the padding edge) and only on an edge that hides content.
 * [atViewEdge] gives the same to a RecyclerView whose cards scroll under its padding.
 */
fun View.applyEdgeFade(axis: FadeAxis, atViewEdge: Boolean = false) {
    val length = resources.getDimensionPixelSize(R.dimen.list_fade_edge)
    val vertical = axis != FadeAxis.Horizontal
    val horizontal = axis != FadeAxis.Vertical
    if (this is BaseGridView || (atViewEdge && this is RecyclerView)) {
        replaceGridFade(GridEdgeFade(vertical, horizontal, length))
        return
    }
    isVerticalFadingEdgeEnabled = vertical
    setFadingEdgeLength(length)
    isHorizontalFadingEdgeEnabled = horizontal
}

private fun RecyclerView.replaceGridFade(fade: GridEdgeFade) {
    for (index in itemDecorationCount - 1 downTo 0) {
        val old = getItemDecorationAt(index)
        if (old is GridEdgeFade) removeItemDecoration(old)
    }
    addItemDecoration(fade)
}

/**
 * Edge fade of a leanback grid. [onDraw] (before the children) opens one offscreen layer of the grid
 * when an edge hides content, [onDrawOver] (after the children) erases a gradient strip of the edge from
 * that layer and composites it back. The layer is a hardware layer: hardware poster bitmaps draw as usual
 * (W0.4a: no software canvas). A grid with no hidden content opens no layer.
 */
private class GridEdgeFade(
    private val vertical: Boolean,
    private val horizontal: Boolean,
    private val length: Int,
) : RecyclerView.ItemDecoration() {

    private val eraser = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val shaderSize = IntArray(2)
    private var layer = NO_LAYER
    private var visible = 0
    private val startShader = arrayOfNulls<Shader>(2)
    private val endShader = arrayOfNulls<Shader>(2)

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        layer = NO_LAYER
        visible = 0
        if (vertical) {
            if (hidesContent(parent, vertical = true, atEnd = false)) visible = visible or TOP
            if (hidesContent(parent, vertical = true, atEnd = true)) visible = visible or BOTTOM
        }
        if (horizontal) {
            if (hidesContent(parent, vertical = false, atEnd = false)) visible = visible or LEFT
            if (hidesContent(parent, vertical = false, atEnd = true)) visible = visible or RIGHT
        }
        if (visible == 0) return
        layer = canvas.saveLayer(0f, 0f, parent.width.toFloat(), parent.height.toFloat(), null)
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (layer == NO_LAYER) return
        val width = parent.width
        val height = parent.height
        val edge = length.toFloat().coerceAtMost(minOf(width, height).toFloat())
        prepareShaders(width, height, edge)
        if (visible and TOP != 0) strip(canvas, startShader[VERTICAL_AXIS], 0f, 0f, width.toFloat(), edge)
        if (visible and BOTTOM != 0) strip(canvas, endShader[VERTICAL_AXIS], 0f, height - edge, width.toFloat(), height.toFloat())
        if (visible and LEFT != 0) strip(canvas, startShader[HORIZONTAL_AXIS], 0f, 0f, edge, height.toFloat())
        if (visible and RIGHT != 0) strip(canvas, endShader[HORIZONTAL_AXIS], width - edge, 0f, width.toFloat(), height.toFloat())
        canvas.restoreToCount(layer)
        layer = NO_LAYER
    }

    private fun strip(canvas: Canvas, shader: Shader?, left: Float, top: Float, right: Float, bottom: Float) {
        eraser.shader = shader
        canvas.drawRect(left, top, right, bottom, eraser)
    }

    /** Gradients in view coordinates, rebuilt only when the grid size changes. */
    private fun prepareShaders(width: Int, height: Int, edge: Float) {
        if (shaderSize[0] == width && shaderSize[1] == height) return
        shaderSize[0] = width
        shaderSize[1] = height
        val clear = Color.TRANSPARENT
        val solid = Color.BLACK
        startShader[VERTICAL_AXIS] = LinearGradient(0f, 0f, 0f, edge, solid, clear, Shader.TileMode.CLAMP)
        endShader[VERTICAL_AXIS] = LinearGradient(0f, height - edge, 0f, height.toFloat(), clear, solid, Shader.TileMode.CLAMP)
        startShader[HORIZONTAL_AXIS] = LinearGradient(0f, 0f, edge, 0f, solid, clear, Shader.TileMode.CLAMP)
        endShader[HORIZONTAL_AXIS] = LinearGradient(width - edge, 0f, width.toFloat(), 0f, clear, solid, Shader.TileMode.CLAMP)
    }

    /**
     * True when the item at the start (or end) of the adapter is not fully inside the grid: it is
     * detached, or it crosses the padded edge. At rest the first item sits on the padded start edge
     * and the last one ends on the padded end edge, so a grid that fits fades nowhere.
     */
    private fun hidesContent(grid: RecyclerView, vertical: Boolean, atEnd: Boolean): Boolean {
        val count = grid.adapter?.itemCount ?: 0
        if (count == 0) return false
        val view = grid.layoutManager?.findViewByPosition(if (atEnd) count - 1 else 0) ?: return true
        return when {
            vertical && atEnd -> view.bottom > grid.height - grid.paddingBottom + TOLERANCE_PX
            vertical -> view.top < grid.paddingTop - TOLERANCE_PX
            atEnd -> view.right > grid.width - grid.paddingRight + TOLERANCE_PX
            else -> view.left < grid.paddingLeft - TOLERANCE_PX
        }
    }

    private companion object {
        const val NO_LAYER = -1
        const val TOP = 1
        const val BOTTOM = 2
        const val LEFT = 4
        const val RIGHT = 8
        const val VERTICAL_AXIS = 0
        const val HORIZONTAL_AXIS = 1
        const val TOLERANCE_PX = 2
    }
}
