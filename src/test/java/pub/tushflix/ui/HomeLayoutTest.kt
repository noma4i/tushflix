package pub.tushflix.ui

import java.io.File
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
            rowTopInsetDp = dimenDp("home_row_top_inset"),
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
    fun heroTextEndsAboveTheRowHeader() {
        val hero = dimenDp("hero_height")
        val top = dimenDp("hero_top")
        // Line heights for text_hero_title / text_hero_meta / text_hero_plot: title 2 x 40,
        // original 4 + 18, meta 8 + 18, plot 12 + 2 x 19 (margins from activity_root.xml).
        val text = top + 80 + 22 + 26 + 12 + 2 * 19
        assertTrue("hero text $text > hero $hero + 8", text <= hero + 8)
    }
}
