package pub.tushflix.ui

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTabsTest {

    private data class Row(val name: String, val apiId: Long, val type: String?, val lastSeen: Long)

    private val fields = HistoryFields<Row>({ it.apiId }, { it.type }, { it.lastSeen })
    private val utc = TimeZone.getTimeZone("UTC")

    private val episode1 = Row("serial-ep1", 1, "serial", 3_000)
    private val episode2 = Row("serial-ep2", 1, "serial", 2_000)
    private val movie = Row("movie", 2, "movie", 1_000)
    private val rows = listOf(movie, episode2, episode1)

    private fun names(tab: HistoryTab, input: List<Row> = rows) = historyRows(input, tab, fields).map { it.name }

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // 2026-12-20 12:00 UTC.
    private val dec20 = 1_797_768_000L

    @Test
    fun allTabHasOneCardPerItemNewestRowFirst() {
        assertEquals(listOf("serial-ep1", "movie"), names(HistoryTab.ALL))
    }

    @Test
    fun allTabPutsMovieFirstWhenItIsNewer() {
        val newMovie = movie.copy(lastSeen = 9_000)
        assertEquals(listOf("movie", "serial-ep1"), names(HistoryTab.ALL, listOf(newMovie, episode2, episode1)))
    }

    @Test
    fun movieTabShowsMoviesOnly() {
        assertEquals(listOf("movie"), names(HistoryTab.MOVIES))
    }

    @Test
    fun serialTabShowsOneCardWithNewestEpisode() {
        assertEquals(listOf("serial-ep1"), names(HistoryTab.SERIALS))
    }

    @Test
    fun threeDTabWithoutRowsIsEmpty() {
        assertTrue(names(HistoryTab.THREE_D).isEmpty())
    }

    @Test
    fun visibleTabsHideTypesWithoutRows() {
        val tabs = visibleTabs(rows, fields)
        assertFalse(HistoryTab.CONCERTS in tabs)
        assertEquals(listOf(HistoryTab.ALL, HistoryTab.MOVIES, HistoryTab.SERIALS), tabs)
    }

    @Test
    fun visibleTabsShowFirstThreeOnEmptyRows() {
        assertEquals(listOf(HistoryTab.ALL, HistoryTab.MOVIES, HistoryTab.SERIALS), visibleTabs(emptyList(), fields))
    }

    @Test
    fun visibleTabsAddTypeWithRows() {
        val tabs = visibleTabs(rows + Row("concert", 3, "concert", 500), fields)
        assertEquals(listOf(HistoryTab.ALL, HistoryTab.MOVIES, HistoryTab.SERIALS, HistoryTab.CONCERTS), tabs)
    }

    @Test
    fun metaOfSerialEpisodeShowsDateAndEpisode() {
        assertEquals("20 dec \u00b7 s02e12", historyCardMeta(dec20, utc, months, season = 2, episode = 12, year = 2020))
    }

    @Test
    fun metaOfMovieShowsDateAndYear() {
        assertEquals("20 dec \u00b7 1983", historyCardMeta(dec20, utc, months, season = 0, episode = 0, year = 1983))
    }

    @Test
    fun metaWithoutYearShowsDateOnly() {
        assertEquals("20 dec", historyCardMeta(dec20, utc, months, season = 0, episode = 0, year = null))
    }
}
