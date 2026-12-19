package pub.tushflix.tvhome

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.model.HistoryEntry
import pub.tushflix.model.HistoryItem
import pub.tushflix.model.Item
import pub.tushflix.model.Posters

class WatchNextSelectionTest {

    private fun entry(
        id: Int,
        time: Int = 100,
        finished: Boolean = false,
        deleted: Boolean = false,
        wide: String = "",
    ) = HistoryEntry(
        time = time,
        deleted = deleted,
        item = HistoryItem(id = id, title = "h$id", finished = finished, posters = Posters(big = "big$id", wide = wide)),
    )

    private fun serial(id: Int, fresh: Int) = Item(id = id, title = "s$id", newItem = fresh, posters = Posters(big = "big$id"))

    @Test
    fun historyKeepsOnlyUnfinishedWithPositionAndWatchedFirst() {
        val result = selectWatchNext(
            history = listOf(
                entry(1), entry(2, time = 0), entry(3, finished = true), entry(4, deleted = true), entry(5),
            ),
            watching = listOf(serial(10, fresh = 2), serial(11, fresh = 0)),
        )
        assertEquals(listOf(1, 5, 10), result.map { it.itemId })
        assertEquals(
            listOf(WatchNextKind.CONTINUE, WatchNextKind.CONTINUE, WatchNextKind.NEW),
            result.map { it.kind },
        )
        assertEquals(100_000L, result[0].positionMs)
        assertEquals(2, result[2].newEpisodes)
    }

    @Test
    fun titleInHistoryAndWatchingAppearsOnceAsContinue() {
        val result = selectWatchNext(listOf(entry(7)), listOf(serial(7, fresh = 3), serial(8, fresh = 1)))
        assertEquals(listOf(7, 8), result.map { it.itemId })
        assertEquals(WatchNextKind.CONTINUE, result[0].kind)
    }

    @Test
    fun resultIsCappedAtTenInOrder() {
        val result = selectWatchNext(
            history = (1..8).map { entry(it) },
            watching = (20..25).map { serial(it, fresh = 1) },
        )
        assertEquals(WATCH_NEXT_MAX, result.size)
        assertEquals((1..8).toList() + listOf(20, 21), result.map { it.itemId })
    }

    @Test
    fun widePosterWinsWhenPresent() {
        val result = selectWatchNext(listOf(entry(1, wide = "wide1"), entry(2)), emptyList())
        assertEquals("wide1", result[0].posterUrl)
        assertEquals(true, result[0].posterIsWide)
        assertEquals("big2", result[1].posterUrl)
        assertEquals(false, result[1].posterIsWide)
    }
}
