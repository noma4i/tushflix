package pub.tushflix.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PruneListsTest {

    @Test
    fun dropsTheFiveOldestOfThirtyFiveSearchLists() {
        val metas = (0 until 35).map { "search:q$it" to it.toLong() }.shuffled(java.util.Random(7))
        val dropped = keysToDrop(metas, "search:", 30)
        assertEquals((0 until 5).map { "search:q$it" }.toSet(), dropped.toSet())
        assertEquals(5, dropped.size)
    }

    @Test
    fun dropsTheTwentyOldestOfFiveHundredTwentyItemsStaleMarksFirst() {
        val rows = (0 until 520).map { "row$it" to if (it < 3) 0L else it.toLong() }.shuffled(java.util.Random(7))
        val dropped = keysToDrop(rows, "", ITEM_KEEP)
        assertEquals((0 until 20).map { "row$it" }.toSet(), dropped.toSet())
        assertEquals(500, rows.size - dropped.size)
    }

    @Test
    fun neverDropsKeysOutsideThePrefix() {
        val metas = listOf("history" to 0L, "account:device" to 1L, "search:a" to 5L, "search:b" to 6L)
        assertEquals(listOf("search:a"), keysToDrop(metas, "search:", 1))
    }

    @Test
    fun keepsAllWhenWithinTheLimit() {
        val metas = listOf("search:a" to 1L, "search:b" to 2L)
        assertTrue(keysToDrop(metas, "search:", 2).isEmpty())
    }

    @Test
    fun equalTimesKeepInputOrder() {
        val metas = listOf("search:a" to 1L, "search:b" to 1L, "search:c" to 1L, "search:d" to 1L)
        assertEquals(listOf("search:c", "search:d"), keysToDrop(metas, "search:", 2))
    }
}
