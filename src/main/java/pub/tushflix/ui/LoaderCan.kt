package pub.tushflix.ui

/** Pure geometry of the brand can animation `raw/tushflix_loading` (W4.7.10, spec 12 P3). */

private const val CAN_CANVAS_WIDTH = 200f
private const val CAN_CANVAS_HEIGHT = 192f

/** Union of the drawing bounds over the loop, without the steam, in canvas units. The lid is inside. */
private const val CAN_DRAWN_LEFT = 64f
private const val CAN_DRAWN_TOP = 36.6f
private const val CAN_DRAWN_RIGHT = 144.4f
private const val CAN_DRAWN_BOTTOM = 140.1f

/** Bounds of a picture canvas inside its container. */
data class CanvasBounds(val left: Float, val top: Float, val width: Float, val height: Float)

/** The canvas of the can, [canvasWidth] wide, placed so that its drawing is centered on [center], [center]. */
private fun canAround(center: Float, canvasWidth: Float): CanvasBounds {
    val unit = canvasWidth / CAN_CANVAS_WIDTH
    return CanvasBounds(
        left = center - (CAN_DRAWN_LEFT + CAN_DRAWN_RIGHT) / 2 * unit,
        top = center - (CAN_DRAWN_TOP + CAN_DRAWN_BOTTOM) / 2 * unit,
        width = canvasWidth,
        height = CAN_CANVAS_HEIGHT * unit,
    )
}

/** The canvas of the can in a square of [side], its drawing as large as [share] of the side allows. */
fun canInSquare(side: Float, share: Float): CanvasBounds {
    val drawn = maxOf(CAN_DRAWN_RIGHT - CAN_DRAWN_LEFT, CAN_DRAWN_BOTTOM - CAN_DRAWN_TOP)
    return canAround(side / 2, CAN_CANVAS_WIDTH * side * share / drawn)
}

/** How far a canvas of [canvasWidth] centered in its parent moves to center the drawing: x, y. */
fun canCenteringShift(canvasWidth: Float): Pair<Float, Float> {
    val bounds = canAround(0f, canvasWidth)
    return bounds.left + bounds.width / 2 to bounds.top + bounds.height / 2
}
