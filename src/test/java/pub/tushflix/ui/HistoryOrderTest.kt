package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryOrderTest {

    private fun order(visible: List<Int>, rows: List<Int>) = orderForDisplay(visible, rows) { it }

    @Test
    fun sameKeysNewOrderKeepsVisibleOrder() {
        assertEquals(listOf(1, 2, 3), order(listOf(1, 2, 3), listOf(3, 1, 2)))
    }

    @Test
    fun newKeyIsAppended() {
        assertEquals(listOf(1, 2, 3, 9), order(listOf(1, 2, 3), listOf(9, 3, 1, 2)))
    }

    @Test
    fun deletedKeyIsGone() {
        assertEquals(listOf(1, 3), order(listOf(1, 2, 3), listOf(3, 1)))
    }

    @Test
    fun repeatedDeliveriesKeepTheFirstOrder() {
        val first = order(emptyList(), listOf(3, 1, 2))
        val second = order(first, listOf(2, 3, 1, 9))
        assertEquals(listOf(3, 1, 2, 9), order(second, listOf(1, 9, 2, 3)))
    }

    @Test
    fun emptyVisibleListGivesRowOrder() {
        assertEquals(listOf(3, 1, 2), order(emptyList(), listOf(3, 1, 2)))
    }
}
