package pub.tushflix.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.NavTarget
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
        val catalog = listOf(
            "catalog:movie::created-",
            "catalog:serial::created-",
            "catalog::25:created-",
            "catalog:concert::created-",
            "catalog:documovie::created-",
            "catalog:docuserial::created-",
            "catalog:tvshow::created-",
            "catalog:serial::updated-",
            "catalog:docuserial::updated-",
            "catalog:tvshow::updated-",
            "shortcut:hot:movie",
        )
        assertEquals(ROW_KEYS, names.take(ROW_KEYS.size))
        assertEquals(catalog, names.drop(ROW_KEYS.size).take(catalog.size))
        assertEquals("history", names[ROW_KEYS.size + catalog.size])
    }

    @Test
    fun catalogKeyJoinsTypeGenreSortAndLeavesMissingPartsEmpty() {
        val table = listOf(
            CatalogSource(type = "movie") to "catalog:movie::created-",
            CatalogSource(type = "", genre = "25") to "catalog::25:created-",
            CatalogSource(type = "serial", genre = "3", sort = "views-") to "catalog:serial:3:views-",
            CatalogSource(type = "", sort = null) to "catalog:::",
        )
        table.forEach { (source, key) -> assertEquals(key, Prefetch.catalogKey(source)) }
    }

    @Test
    fun catalogSourcesHaveNoDuplicateKeys() {
        val keys = catalogSources().map { Prefetch.catalogKey(it) }
        assertEquals(13, keys.size)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun stepNamesHaveNoDuplicateKeysAndHotMovieRunsOnce() {
        val names = Prefetch.stepNames()
        assertEquals(names.size, names.toSet().size)
        assertEquals(1, names.count { it == "shortcut:hot:movie" })
    }

    @Test
    fun newestRailItemSharesTheHomePopularRowKey() {
        assertEquals("shortcut:popular:movie", Prefetch.catalogKey(NavTarget.NEWEST.source!!))
    }

    @Test
    fun runAllSyncsHomeAndCatalogWithTheStartWindowAndUserListsWithZero() {
        val steps = Prefetch.stepTtls()
        val userStart = steps.indexOfFirst { it.first == "history" }
        assertTrue(userStart > ROW_KEYS.size)
        assertTrue(steps.take(userStart).all { it.second == Ttl.START_WINDOW })
        assertTrue(steps.drop(userStart).all { it.second == 0L })
        assertEquals(5 * minute, Ttl.START_WINDOW)
    }

    @Test
    fun longBackgroundRuns() {
        val left = 1_000_000L
        assertTrue(shouldPrefetchOnStart(left, left + 600 * minute))
    }
}
