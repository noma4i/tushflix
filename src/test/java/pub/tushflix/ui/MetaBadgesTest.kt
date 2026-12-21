package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.R
import pub.tushflix.model.Item

class MetaBadgesTest {

    @Test
    fun fullItemGivesFourBadgesInScreenOrder() {
        val badges = metaBadges(
            Item(year = 2024, kinopoiskRating = 7.672, imdbRating = 8.0, quality = "2160"),
        )
        assertEquals(
            listOf(
                MetaBadge(BadgeMark.YEAR, "2024"),
                MetaBadge(BadgeMark.KINOPOISK, "7.7"),
                MetaBadge(BadgeMark.IMDB, "8.0"),
                MetaBadge(BadgeMark.UHD, "2160p"),
            ),
            badges,
        )
    }

    @Test
    fun missingValuesGiveNoBadge() {
        val none = listOf<MetaBadge?>(null, null, null, null)
        assertEquals(none, metaBadges(Item(year = 0, kinopoiskRating = 0.0, imdbRating = 0.0, quality = "")))
        assertEquals(none, metaBadges(Item(year = null, kinopoiskRating = null, imdbRating = null, quality = null)))
        assertEquals(none, metaBadges(Item(year = 0, quality = "HDRip")))
    }

    @Test
    fun qualityLinesPickTheTile() {
        assertEquals(MetaBadge(BadgeMark.HD, "1080p"), metaBadges(Item(quality = "1080"))[3])
        assertEquals(MetaBadge(BadgeMark.HD, "720p"), metaBadges(Item(quality = "720"))[3])
        assertEquals(MetaBadge(BadgeMark.SD, "480p"), metaBadges(Item(quality = "480"))[3])
    }

    @Test
    fun marksCarryTileAndDescription() {
        assertEquals(null, BadgeMark.YEAR.tile)
        assertEquals(R.string.badge_kp, BadgeMark.KINOPOISK.tile?.label)
        assertEquals(R.string.badge_kp_description, BadgeMark.KINOPOISK.description)
        assertEquals(R.string.badge_4k, BadgeMark.UHD.tile?.label)
        assertEquals(R.string.badge_hd, BadgeMark.HD.tile?.label)
        assertEquals(R.string.badge_sd, BadgeMark.SD.tile?.label)
    }
}
