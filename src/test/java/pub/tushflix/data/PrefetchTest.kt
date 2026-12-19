package pub.tushflix.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import pub.tushflix.ui.ROW_KEYS
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefetchTest {

    private val minute = 60_000L

    @Test
    fun neverInBackgroundSkips() {
        assertFalse(shouldPrefetchOnStart(null, 1_000_000L))
    }

    @Test
    fun shortBackgroundSkips() {
        val left = 1_000_000L
        assertFalse(shouldPrefetchOnStart(left, left + 14 * minute + 59_999L))
    }

    @Test
    fun fifteenMinutesRuns() {
        val left = 1_000_000L
        assertTrue(shouldPrefetchOnStart(left, left + 15 * minute))
    }

    @Test
    fun homeFeedsKeepScreenRowOrder() {
        assertEquals(ROW_KEYS, homeFeeds { error("not fetched") }.map { it.key })
    }

    @Test
    fun runAllStartsWithHomeFeeds() {
        val names = Prefetch.stepNames()
        assertEquals(ROW_KEYS, names.take(ROW_KEYS.size))
        assertEquals("history", names[ROW_KEYS.size])
    }

    @Test
    fun longBackgroundRuns() {
        val left = 1_000_000L
        assertTrue(shouldPrefetchOnStart(left, left + 600 * minute))
    }
}
