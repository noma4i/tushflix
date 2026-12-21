package pub.tushflix.ui

import kotlin.math.ceil

/**
 * Vertical budget of the home screen, in dp (spec 07 R2.4a, W0.5d). The dimen values come in as
 * arguments; the caption numbers match component_poster_card.xml (title 14sp x 2 lines, meta 13sp)
 * and the hero numbers match the text blocks of activity_root.xml.
 */
internal object HomeLayout {
    const val SCREEN_HEIGHT_DP = 540
    const val BOTTOM_GAP_DP = 12
    const val MIN_PEEK_DP = 24
    const val ROW_HEADER_DP = 24
    const val CAPTION_TITLE_MARGIN_DP = 8
    const val CAPTION_TITLE_LINE_DP = 18
    const val CAPTION_TITLE_LINES = 2
    const val CAPTION_META_MARGIN_DP = 2
    const val CAPTION_META_LINE_DP = 18

    const val HERO_TITLE_FIRST_LINE_DP = 46
    const val HERO_TITLE_NEXT_LINE_DP = 40
    const val HERO_ORIGINAL_DP = 24
    const val HERO_META_DP = 28
    const val HERO_PLOT_MARGIN_DP = 12
    const val HERO_PLOT_FIRST_LINE_DP = 21
    const val HERO_PLOT_NEXT_LINE_DP = 19
    const val HERO_PLOT_MAX_LINES = 2

    /** Title (2 lines) and the optional meta line under the poster. */
    fun captionDp(withMeta: Boolean): Int {
        val title = CAPTION_TITLE_MARGIN_DP + CAPTION_TITLE_LINES * CAPTION_TITLE_LINE_DP
        return if (withMeta) title + CAPTION_META_MARGIN_DP + CAPTION_META_LINE_DP else title
    }

    /**
     * Rows top to the bottom edge of the selected focused card: header space, row padding, card margin,
     * poster, caption, scale overflow.
     */
    fun rowExtentDp(headerSpaceDp: Int, rowTopPaddingDp: Int, cardHeightDp: Int, cardSpacingDp: Int, focusScale: Float): Int {
        val cardDp = cardHeightDp + captionDp(withMeta = true)
        val overflow = ceil(cardDp * (focusScale - 1f) / 2f).toInt()
        return headerSpaceDp + rowTopPaddingDp + cardSpacingDp + cardDp + overflow
    }

    /** True when the row ends at least [BOTTOM_GAP_DP] above the bottom edge. */
    fun rowFits(heroHeightDp: Int, extentDp: Int): Boolean =
        heroHeightDp + extentDp + BOTTOM_GAP_DP <= SCREEN_HEIGHT_DP

    /** Screen top to the header of the row under the selected one. */
    fun nextHeaderTopDp(
        heroHeightDp: Int,
        headerSpaceDp: Int,
        rowTopPaddingDp: Int,
        rowBottomPaddingDp: Int,
        cardHeightDp: Int,
        cardSpacingDp: Int,
        withMeta: Boolean,
    ): Int = heroHeightDp + headerSpaceDp + rowTopPaddingDp + cardSpacingDp + cardHeightDp + captionDp(withMeta) +
        cardSpacingDp + rowBottomPaddingDp

    /** Screen top to the posters of the row under the selected one. */
    fun nextCardsTopDp(nextHeaderTopDp: Int, nextRowTopPaddingDp: Int, cardSpacingDp: Int): Int =
        nextHeaderTopDp + ROW_HEADER_DP + nextRowTopPaddingDp + cardSpacingDp

    /** Height of the hero text from the screen top; [plotLines] 0 = no plot. */
    fun heroTextDp(heroTopDp: Int, titleLines: Int, hasOriginal: Boolean, hasMeta: Boolean, plotLines: Int): Int {
        var height = heroTopDp + HERO_TITLE_FIRST_LINE_DP + (titleLines - 1) * HERO_TITLE_NEXT_LINE_DP
        if (hasOriginal) height += HERO_ORIGINAL_DP
        if (hasMeta) height += HERO_META_DP
        if (plotLines > 0) {
            height += HERO_PLOT_MARGIN_DP + HERO_PLOT_FIRST_LINE_DP + (plotLines - 1) * HERO_PLOT_NEXT_LINE_DP
        }
        return height
    }

    /** Whole plot lines that fit under the title block inside [heroHeightDp]. */
    fun heroPlotLines(heroHeightDp: Int, heroTopDp: Int, titleLines: Int, hasOriginal: Boolean, hasMeta: Boolean): Int =
        (HERO_PLOT_MAX_LINES downTo 1).firstOrNull {
            heroTextDp(heroTopDp, titleLines, hasOriginal, hasMeta, it) <= heroHeightDp
        } ?: 0
}
