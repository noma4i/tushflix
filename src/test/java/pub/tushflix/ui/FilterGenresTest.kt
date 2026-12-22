package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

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
    fun typeChange() {
        val picked = genreTypeOf("movie")
        assertEquals("movie -> serial keeps the genre", true, genreFits(picked, "serial"))
        assertEquals("movie -> concert drops the genre", false, genreFits(picked, "concert"))
    }
}
