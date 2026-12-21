package pub.tushflix.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.ui.components.FOCUS_SCALE

class HomeLayoutTest {

    private fun dimenDp(name: String): Int {
        val xml = File("src/main/res/values/dimens.xml").readText()
        val match = Regex("""<dimen name="$name">(\d+)dp</dimen>""").find(xml)
        return requireNotNull(match) { "dimen $name" }.groupValues[1].toInt()
    }

    @Test
    fun firstRowEndsTwelveDpAboveTheBottomEdge() {
        val hero = dimenDp("hero_height")
        val extent = HomeLayout.rowExtentDp(
            headerSpaceDp = dimenDp("home_row_header_space"),
            rowTopPaddingDp = dimenDp("lb_browse_expanded_selected_row_top_padding"),
            cardHeightDp = dimenDp("card_height"),
            cardSpacingDp = dimenDp("card_spacing"),
            focusScale = FOCUS_SCALE,
        )
        assertTrue(
            "hero $hero + row $extent + ${HomeLayout.BOTTOM_GAP_DP} > ${HomeLayout.SCREEN_HEIGHT_DP}",
            HomeLayout.rowFits(hero, extent),
        )
    }

    @Test
    fun nextRowCardsPeekWithAndWithoutMetaLine() {
        for (withMeta in listOf(false, true)) {
            val header = HomeLayout.nextHeaderTopDp(
                heroHeightDp = dimenDp("hero_height"),
                headerSpaceDp = dimenDp("home_row_header_space"),
                rowTopPaddingDp = dimenDp("lb_browse_expanded_selected_row_top_padding"),
                rowBottomPaddingDp = dimenDp("lb_browse_expanded_row_no_hovercard_bottom_padding"),
                cardHeightDp = dimenDp("card_height"),
                cardSpacingDp = dimenDp("card_spacing"),
                withMeta = withMeta,
            )
            val cards = HomeLayout.nextCardsTopDp(header, dimenDp("lb_browse_item_vertical_spacing"), dimenDp("card_spacing"))
            val peek = HomeLayout.SCREEN_HEIGHT_DP - cards
            assertTrue("meta $withMeta: peek $peek < ${HomeLayout.MIN_PEEK_DP}", peek >= HomeLayout.MIN_PEEK_DP)
        }
    }

    @Test
    fun heroTextFitsTheHeroForBothTitleHeights() {
        val hero = dimenDp("hero_height")
        val top = dimenDp("hero_top")
        for (titleLines in 1..2) {
            for (hasOriginal in listOf(false, true)) {
                val plot = HomeLayout.heroPlotLines(hero, top, titleLines, hasOriginal, hasMeta = true)
                val text = HomeLayout.heroTextDp(top, titleLines, hasOriginal, hasMeta = true, plotLines = plot)
                assertTrue("title $titleLines original $hasOriginal: text $text > hero $hero", text <= hero)
            }
        }
    }

    @Test
    fun heroPlotShrinksByWholeLinesUnderATwoLineTitle() {
        val hero = dimenDp("hero_height")
        val top = dimenDp("hero_top")
        assertEquals(2, HomeLayout.heroPlotLines(hero, top, titleLines = 1, hasOriginal = true, hasMeta = true))
        assertEquals(1, HomeLayout.heroPlotLines(hero, top, titleLines = 2, hasOriginal = false, hasMeta = true))
        assertEquals(0, HomeLayout.heroPlotLines(hero, top, titleLines = 2, hasOriginal = true, hasMeta = true))
    }
}
