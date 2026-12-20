package pub.tushflix.ui

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTabsTest {

    private data class Row(val name: String, val apiId: Long, val mediaId: Long, val type: String?, val lastSeen: Long)

    private val fields = HistoryFields<Row>({ it.apiId }, { it.mediaId }, { it.type }, { it.lastSeen })
    private val utc = TimeZone.getTimeZone("UTC")

    // 2023-11-14 00:00 UTC and the next day.
    private val day1 = 1_699_920_000L
    private val day2 = day1 + 86_400L

    private val episode1 = Row("serial-ep1", 1, 11, "serial", day2 + 7_200)
    private val episode2 = Row("serial-ep2", 1, 12, "serial", day2 + 3_600)
    private val movie = Row("movie", 2, 21, "movie", day1 + 600)
    private val rows = listOf(movie, episode2, episode1)

    private fun cells(tab: HistoryTab, input: List<Row> = rows) =
        historyCards(input, tab, fields, utc) { "day-${localDay(it, utc)}" }

    private fun names(list: List<HistoryCell<Row>>): List<String> = list.map {
        when (it) {
            is HistoryCell.Header -> "H:${it.text}"
            is HistoryCell.Card -> it.row.name
        }
    }

    @Test
    fun allMoviesKeepsNewestRowPerItemWithDayHeaders() {
        val d1 = "H:day-${localDay(day1, utc)}"
        val d2 = "H:day-${localDay(day2, utc)}"
        assertEquals(listOf(d2, "serial-ep1", d1, "movie"), names(cells(HistoryTab.ALL_MOVIES)))
    }

    @Test
    fun allEpisodesKeepsEveryRow() {
        val cards = cells(HistoryTab.ALL_EPISODES).filterIsInstance<HistoryCell.Card<Row>>()
        assertEquals(listOf("serial-ep1", "serial-ep2", "movie"), cards.map { it.row.name })
    }

    @Test
    fun movieTabShowsMoviesOnly() {
        assertEquals(listOf("movie"), cells(HistoryTab.MOVIES).filterIsInstance<HistoryCell.Card<Row>>().map { it.row.name })
    }

    @Test
    fun serialTabShowsOneCardPerSerial() {
        val cards = cells(HistoryTab.SERIALS).filterIsInstance<HistoryCell.Card<Row>>()
        assertEquals(listOf("serial-ep1"), cards.map { it.row.name })
    }

    @Test
    fun headersSplitByLocalDayInZone() {
        val first = localDay(day1, utc)
        val headers = cells(HistoryTab.ALL_EPISODES).filterIsInstance<HistoryCell.Header>()
        assertEquals(listOf(first + 1, first), headers.map { it.day })
        // 23:30 UTC on day1 is already day2 in UTC+2.
        val plus2 = TimeZone.getTimeZone("GMT+02:00")
        val late = Row("late", 3, 31, "movie", day1 + 23 * 3_600 + 1_800)
        val shifted = historyCards(listOf(late, movie), HistoryTab.ALL_MOVIES, fields, plus2) { "x" }
        assertEquals(listOf("x", "late", "x", "movie"), shifted.map {
            when (it) {
                is HistoryCell.Header -> "x"
                is HistoryCell.Card -> it.row.name
            }
        })
    }

    @Test
    fun threeDTabWithoutRowsIsEmpty() {
        assertTrue(cells(HistoryTab.THREE_D).isEmpty())
    }
}
