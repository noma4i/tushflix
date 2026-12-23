package pub.tushflix.ui.components

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.annotation.ColorRes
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
 * [topOverPicture] marks a grid whose top edge lies over a picture, [surface] is the colour under the
 * grid: up to API 25 the painted fade goes to it, from API 26 every device draws with a layer (spec 10 M4.5).
 */
fun View.applyEdgeFade(
    axis: FadeAxis,
    atViewEdge: Boolean = false,
    topOverPicture: Boolean = false,
    @ColorRes surface: Int = R.color.tushflix_background,
) {
    val length = resources.getDimensionPixelSize(R.dimen.list_fade_edge)
    val vertical = axis != FadeAxis.Horizontal
    val horizontal = axis != FadeAxis.Vertical
    if (this is BaseGridView || (atViewEdge && this is RecyclerView)) {
        val paintColor = if (paintsEdgeFade(Build.VERSION.SDK_INT)) context.getColor(surface) else null
        replaceGridFade(GridEdgeFade(vertical, horizontal, length, paintColor, topOverPicture))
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

/** Android 7.1 or older: the renderer pays for a whole-grid layer (spec 10 M4.5). */
internal fun paintsEdgeFade(sdk: Int): Boolean = sdk <= 25

/** A rectangle in grid coordinates. Mutable, so a draw pass allocates nothing. */
internal class Bounds(var left: Float = 0f, var top: Float = 0f, var right: Float = 0f, var bottom: Float = 0f) {
    fun set(left: Float, top: Float, right: Float, bottom: Float) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }
}

/**
 * The part of [strip] to paint for [child]: the whole depth of the strip, only along the extent of the
 * child. [alongX] is true for a top or bottom strip. False, and [out] unchanged, when the child does not
 * reach into the strip.
 */
internal fun coverStrip(strip: Bounds, child: Bounds, alongX: Boolean, out: Bounds): Boolean {
    if (child.left >= strip.right || child.right <= strip.left) return false
    if (child.top >= strip.bottom || child.bottom <= strip.top) return false
    if (alongX) {
        out.set(maxOf(strip.left, child.left), strip.top, minOf(strip.right, child.right), strip.bottom)
    } else {
        out.set(strip.left, maxOf(strip.top, child.top), strip.right, minOf(strip.bottom, child.bottom))
    }
    return true
}

/**
 * Edge fade of a leanback grid, drawn one of two ways chosen once per grid. A grid with no hidden
 * content draws nothing in either.
 *
 * Layer ([paintColor] null): [onDraw] (before the children) opens one offscreen layer of the grid when an
 * edge hides content, [onDrawOver] (after the children) erases a gradient strip of the edge from that
 * layer and composites it back. The layer is a hardware layer: hardware poster bitmaps draw as usual
 * (W0.4a: no software canvas).
 *
 * Painted (up to API 25, spec 10 M4.5): no layer. After the children a gradient of [paintColor] is drawn
 * over each child that reaches into the strip of an edge. With [topOverPicture] the top edge keeps the
 * layer way, opened only while a child is cut by that edge.
 */
private class GridEdgeFade(
    private val vertical: Boolean,
    private val horizontal: Boolean,
    private val length: Int,
    private val paintColor: Int?,
    private val topOverPicture: Boolean,
) : RecyclerView.ItemDecoration() {

    private val eraser = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val painter = Paint()
    private val stripBounds = Bounds()
    private val childBounds = Bounds()
    private val coverBounds = Bounds()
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
        if (paintColor != null && !(topOverPicture && visible and TOP != 0 && cutAtTop(parent))) return
        layer = canvas.saveLayer(0f, 0f, parent.width.toFloat(), parent.height.toFloat(), null)
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (visible == 0) return
        val width = parent.width
        val height = parent.height
        val edge = length.toFloat().coerceAtMost(minOf(width, height).toFloat())
        prepareShaders(width, height, edge)
        if (layer != NO_LAYER) {
            // A painted grid opens the layer for its top edge only.
            val erased = if (paintColor == null) visible else TOP
            if (erased and TOP != 0) strip(canvas, startShader[VERTICAL_AXIS], 0f, 0f, width.toFloat(), edge)
            if (erased and BOTTOM != 0) strip(canvas, endShader[VERTICAL_AXIS], 0f, height - edge, width.toFloat(), height.toFloat())
            if (erased and LEFT != 0) strip(canvas, startShader[HORIZONTAL_AXIS], 0f, 0f, edge, height.toFloat())
            if (erased and RIGHT != 0) strip(canvas, endShader[HORIZONTAL_AXIS], width - edge, 0f, width.toFloat(), height.toFloat())
            canvas.restoreToCount(layer)
            layer = NO_LAYER
        }
        if (paintColor != null) paintEdges(canvas, parent, edge)
    }

    private fun strip(canvas: Canvas, shader: Shader?, left: Float, top: Float, right: Float, bottom: Float) {
        eraser.shader = shader
        canvas.drawRect(left, top, right, bottom, eraser)
    }

    private fun paintEdges(canvas: Canvas, parent: RecyclerView, edge: Float) {
        val width = parent.width.toFloat()
        val height = parent.height.toFloat()
        val painted = if (topOverPicture) visible and TOP.inv() else visible
        if (painted and TOP != 0) {
            stripBounds.set(0f, 0f, width, edge)
            paintStrip(canvas, parent, startShader[VERTICAL_AXIS], alongX = true)
        }
        if (painted and BOTTOM != 0) {
            stripBounds.set(0f, height - edge, width, height)
            paintStrip(canvas, parent, endShader[VERTICAL_AXIS], alongX = true)
        }
        if (painted and LEFT != 0) {
            stripBounds.set(0f, 0f, edge, height)
            paintStrip(canvas, parent, startShader[HORIZONTAL_AXIS], alongX = false)
        }
        if (painted and RIGHT != 0) {
            stripBounds.set(width - edge, 0f, width, height)
            paintStrip(canvas, parent, endShader[HORIZONTAL_AXIS], alongX = false)
        }
    }

    /** Paints [stripBounds] over every child that reaches into it. */
    private fun paintStrip(canvas: Canvas, parent: RecyclerView, shader: Shader?, alongX: Boolean) {
        painter.shader = shader
        for (index in 0 until parent.childCount) {
            if (!readDrawnBounds(parent.getChildAt(index))) continue
            if (!coverStrip(stripBounds, childBounds, alongX, coverBounds)) continue
            canvas.drawRect(coverBounds.left, coverBounds.top, coverBounds.right, coverBounds.bottom, painter)
        }
    }

    private fun cutAtTop(parent: RecyclerView): Boolean {
        for (index in 0 until parent.childCount) {
            if (!readDrawnBounds(parent.getChildAt(index))) continue
            if (childBounds.top < -TOLERANCE_PX && childBounds.bottom > TOLERANCE_PX) return true
        }
        return false
    }

    /** Puts where [child] is drawn, translation and focus scale included, into [childBounds]; false when unseen. */
    private fun readDrawnBounds(child: View): Boolean {
        if (child.visibility != View.VISIBLE || child.alpha == 0f) return false
        val left = child.left + child.translationX + child.pivotX * (1 - child.scaleX)
        val top = child.top + child.translationY + child.pivotY * (1 - child.scaleY)
        childBounds.set(left, top, left + child.width * child.scaleX, top + child.height * child.scaleY)
        return true
    }

    /**
     * Gradients in view coordinates, rebuilt only when the grid size changes. The layer way reads only
     * their alpha, so one set serves both ways.
     */
    private fun prepareShaders(width: Int, height: Int, edge: Float) {
        if (shaderSize[0] == width && shaderSize[1] == height) return
        shaderSize[0] = width
        shaderSize[1] = height
        val solid = paintColor ?: Color.BLACK
        val clear = if (paintColor == null) Color.TRANSPARENT else paintColor and RGB_MASK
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
        const val RGB_MASK = 0x00FFFFFF
    }
}
