package pub.tushflix.ui

import kotlin.math.abs
import kotlin.math.roundToInt

/** Time of a full rail open or close (spec 07 W7.3). */
internal const val RAIL_MS = 220L

/** Vertical size of a rail section header: text height and the margins around it, px. */
internal data class HeaderSize(val height: Int, val top: Int, val bottom: Int)

/** Everything the rail draws at one point of its single 0..1 progress. */
internal data class RailFrame(
    val width: Int,
    val header: HeaderSize,
    /** Labels, brand name, headers, dim, shadow and the background blend. */
    val alpha: Float,
)

internal fun railFrame(progress: Float, collapsedWidth: Int, expandedWidth: Int, header: HeaderSize): RailFrame {
    val p = progress.coerceIn(0f, 1f)
    fun scaled(full: Int): Int = (full * p).roundToInt()
    return RailFrame(
        width = collapsedWidth + scaled(expandedWidth - collapsedWidth),
        header = HeaderSize(scaled(header.height), scaled(header.top), scaled(header.bottom)),
        alpha = p,
    )
}

/** One run of the rail animator. It starts at the current value, so a reversal never jumps. */
internal data class RailMove(val from: Float, val to: Float, val durationMs: Long)

internal fun railMove(current: Float, expand: Boolean): RailMove {
    val target = if (expand) 1f else 0f
    return RailMove(current, target, (RAIL_MS * abs(target - current)).roundToInt().toLong())
}

/** Alphas of the watching badge: the pill belongs to the expanded rail, the dot to the collapsed one. */
internal data class BadgeAlphas(val pill: Float, val dot: Float)

/** [presence] 0..1 = how far the badge itself has faded in (0 = no new episodes). */
internal fun badgeAlphas(presence: Float, progress: Float): BadgeAlphas =
    BadgeAlphas(pill = presence * progress, dot = presence * (1f - progress))
