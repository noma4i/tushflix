package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.R
import pub.tushflix.model.Item

class MetaBadgesTest {

    @Test
    fun fullItemGivesThreeBadgesInScreenOrder() {
        val badges = metaBadges(
            Item(year = 2024, kinopoiskRating = 7.672, imdbRating = 8.0, quality = "2160"),
        )
        assertEquals(
            listOf(
                MetaBadge(BadgeMark.YEAR, "2024"),
                MetaBadge(BadgeMark.KINOPOISK, "7.7"),
                MetaBadge(BadgeMark.IMDB, "8.0"),
            ),
            badges,
        )
    }

    @Test
    fun missingValuesGiveNoBadge() {
        val none = listOf<MetaBadge?>(null, null, null)
        assertEquals(none, metaBadges(Item(year = 0, kinopoiskRating = 0.0, imdbRating = 0.0)))
        assertEquals(none, metaBadges(Item(year = null, kinopoiskRating = null, imdbRating = null)))
    }

    @Test
    fun marksCarryTileAndDescription() {
        assertEquals(null, BadgeMark.YEAR.tile)
        assertEquals(R.string.badge_kp, BadgeMark.KINOPOISK.tile?.label)
        assertEquals(R.string.badge_kp_description, BadgeMark.KINOPOISK.description)
    }
}
