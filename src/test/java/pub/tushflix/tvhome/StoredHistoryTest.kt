package pub.tushflix.tvhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.Item
import pub.tushflix.model.Posters

class StoredHistoryTest {

    private fun row(
        id: Long,
        time: Long = 100,
        duration: Long = 5400,
        finished: Boolean = false,
        lastSeen: Long = id,
    ) = StoredHistory(id, "t$id", "poster$id", time, duration, finished, lastSeen)

    private fun serial(id: Int, fresh: Int) = Item(id = id, title = "s$id", newItem = fresh, posters = Posters(big = "big$id"))

    @Test
    fun mapperOrdersByLastSeenAndKeepsUnfinishedOnly() {
        val watchNext = selectWatchNext(
            history = storedHistory(
                listOf(row(1, lastSeen = 10), row(2, lastSeen = 30), row(3, finished = true, lastSeen = 40), row(4, time = 0)),
            ),
            watching = listOf(serial(20, fresh = 3)),
        )
        assertEquals(listOf(2, 1, 20), watchNext.map { it.itemId })
        assertEquals(
            listOf(WatchNextKind.CONTINUE, WatchNextKind.CONTINUE, WatchNextKind.NEW),
            watchNext.map { it.kind },
        )
    }

    @Test
    fun mapperCarriesPositionDurationTitleAndPoster() {
        val entry = selectWatchNext(storedHistory(listOf(row(7, time = 60, duration = 7200))), emptyList()).single()
        assertEquals(60_000L, entry.positionMs)
        assertEquals(7_200_000L, entry.durationMs)
        assertEquals("t7", entry.title)
        assertEquals("poster7", entry.posterUrl)
        assertFalse(entry.posterIsWide)
    }

    @Test
    fun serialInHistoryStaysContinueWhenItHasNewEpisodes() {
        val entry = selectWatchNext(storedHistory(listOf(row(5))), listOf(serial(5, fresh = 2))).single()
        assertEquals(WatchNextKind.CONTINUE, entry.kind)
    }

    @Test
    fun noRowsGiveNoEntries() {
        assertEquals(emptyList<WatchNextEntry>(), selectWatchNext(storedHistory(emptyList()), emptyList()))
    }

    @Test
    fun debounceSkipsRunWithinGap() {
        assertTrue(shouldSyncNow(lastRunAt = null, now = 1_000))
        assertFalse(shouldSyncNow(lastRunAt = 1_000, now = 1_000 + SYNC_DEBOUNCE_MS - 1))
        assertTrue(shouldSyncNow(lastRunAt = 1_000, now = 1_000 + SYNC_DEBOUNCE_MS))
        assertTrue(shouldSyncNow(lastRunAt = 5_000, now = 1_000))
    }
}
