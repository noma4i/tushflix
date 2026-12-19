package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryMetaTest {

    // Same text as the string resource history_time_of; "\u0438\u0437" is the word "of".
    private val timeOf = "%1\$s \u0438\u0437 %2\$s"

    @Test
    fun yearAndProgress() {
        assertEquals("1983 · 112:10 \u0438\u0437 116:21", historyMetaText(1983, 6730, 6981, timeOf))
    }

    @Test
    fun zeroWatchedShowsYearOnly() {
        assertEquals("2026", historyMetaText(2026, 0, 3405, timeOf))
    }

    @Test
    fun noYearShowsTimeOnly() {
        assertEquals("5:00", historyMetaText(null, 300, 0, timeOf))
    }
}
