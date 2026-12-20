package pub.tushflix.ui

import kotlin.math.ceil

/**
 * Vertical budget of the selected home row, in dp (spec 07 R2.4a). The dimen values come in as
 * arguments; the caption numbers match component_poster_card.xml (title 14sp x 2 lines, meta 13sp).
 */
internal object HomeLayout {
    const val SCREEN_HEIGHT_DP = 540
    const val BOTTOM_GAP_DP = 12
    const val CAPTION_TITLE_MARGIN_DP = 8
    const val CAPTION_TITLE_LINE_DP = 17
    const val CAPTION_TITLE_LINES = 2
    const val CAPTION_META_MARGIN_DP = 2
    const val CAPTION_META_LINE_DP = 16

    /** Title (2 lines) and meta line under the poster. */
    fun captionDp(): Int =
        CAPTION_TITLE_MARGIN_DP + CAPTION_TITLE_LINES * CAPTION_TITLE_LINE_DP +
            CAPTION_META_MARGIN_DP + CAPTION_META_LINE_DP

    /** Rows top to the bottom edge of the focused card: top inset, poster, caption, card margin, scale overflow. */
    fun rowExtentDp(rowTopInsetDp: Int, cardHeightDp: Int, cardSpacingDp: Int, focusScale: Float): Int {
        val cardDp = cardHeightDp + captionDp()
        val overflow = ceil(cardDp * (focusScale - 1f) / 2f).toInt()
        return rowTopInsetDp + cardHeightDp + captionDp() + cardSpacingDp + overflow
    }

    /** True when the row ends at least [BOTTOM_GAP_DP] above the bottom edge. */
    fun rowFits(heroHeightDp: Int, extentDp: Int): Boolean =
        heroHeightDp + extentDp + BOTTOM_GAP_DP <= SCREEN_HEIGHT_DP
}
