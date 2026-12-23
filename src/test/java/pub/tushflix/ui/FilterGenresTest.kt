package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.data.hidesWhole

class FilterGenresTest {

    @Test
    fun genreTypePerItemType() {
        val cases = listOf(
            "movie" to "movie",
            "serial" to "movie",
            "3D" to "movie",
            "concert" to "music",
            "documovie" to "docu",
            "docuserial" to "docu",
            "tvshow" to "tvshow",
        )
        for ((itemType, genreType) in cases) assertEquals(itemType, genreType, genreTypeOf(itemType))
    }

    @Test
    fun genreFit() {
        val cases = listOf(
            Triple("movie", "movie", true),
            Triple("music", "movie", false),
            Triple(null, "concert", true),
            Triple("", "tvshow", true),
            Triple("  ", "documovie", true),
        )
        for ((genreType, itemType, fits) in cases) {
            assertEquals("$genreType for $itemType", fits, genreFits(genreType, itemType))
        }
    }

    @Test
    fun optionsOfHiddenContentAreNotOffered() {
        val types = listOf("movie", "serial", "3D", "concert", "documovie", "docuserial", "tvshow")
        val genres = listOf(1, 12, 21, 23, 24, 25, 26)
        val countries = listOf(1, 2, 3, 6, 7, 17, 30, 34, 36, 38, 68)
        fun offered(vararg on: HiddenSwitch): Triple<List<String>, List<Int>, List<Int>> {
            val hidden = HiddenContent(on.toSet())
            return Triple(
                filterTypes(hidden).map { it.first },
                genres.filterNot { hidden.hidesWhole(genreId = it) },
                countries.filterNot { hidden.hidesWhole(countryId = it) },
            )
        }
        val all = Triple(types, genres, countries)
        val cases = listOf(
            HiddenSwitch.CONCERTS to all.copy(first = types - "concert"),
            HiddenSwitch.DOCUMENTARY to all.copy(first = types - "documovie" - "docuserial", second = genres - 24),
            HiddenSwitch.TV_SHOWS to all.copy(first = types - "tvshow"),
            HiddenSwitch.ANIME to all.copy(second = genres - 25),
            HiddenSwitch.HORROR to all.copy(second = genres - 12),
            HiddenSwitch.EROTIC to all.copy(second = genres - 21),
            HiddenSwitch.SHORTS to all.copy(second = genres - 26),
            HiddenSwitch.CARTOONS to all,
            HiddenSwitch.LOW_RATING to all,
            HiddenSwitch.CHINA to all.copy(third = countries - 6 - 17 - 68),
            HiddenSwitch.INDIA to all.copy(third = countries - 38),
            HiddenSwitch.USSR to all.copy(third = countries - 3),
        )
        assertEquals(all, offered())
        cases.forEach { (switch, expected) -> assertEquals(switch.name, expected, offered(switch)) }
    }

    @Test
    fun typeChange() {
        val picked = genreTypeOf("movie")
        assertEquals("movie -> serial keeps the genre", true, genreFits(picked, "serial"))
        assertEquals("movie -> concert drops the genre", false, genreFits(picked, "concert"))
    }
}
