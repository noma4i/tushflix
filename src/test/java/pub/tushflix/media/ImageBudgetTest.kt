package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** Shared ceiling = video + images, floor 64 MB at most, one budget per kind; every budget is 1 byte at least. */
class ImageBudgetTest {

    @Test
    fun budgetsAreNeverZero() {
        val noSpace = effectiveLimits(CacheMode.MANUAL, 900, 200, freeBytes = 100 * MB, totalBytes = 8 * GB)
        val cases = listOf(
            CacheLimits(0L, 0L) to KindBudgets(1L, 1L, 1L, 1L),
            CacheLimits(0L, 30 * MB) to KindBudgets(30 * MB, 30 * MB, 30 * MB, 1L),
            CacheLimits(50 * MB, 0L) to KindBudgets(50 * MB, 50 * MB, 1L, 50 * MB),
            CacheLimits(1 * GB, 200 * MB) to KindBudgets(1 * GB + 200 * MB, 64 * MB, 200 * MB, 1 * GB),
            noSpace to KindBudgets(1L, 1L, 1L, 1L),
        )
        for ((limits, expected) in cases) assertEquals("$limits", expected, kindBudgets(limits))
    }

    @Test
    fun lowFreeSpaceGivesImagesOnly() {
        val limits = autoLimits(freeBytes = 0L, totalBytes = 8 * GB)
        assertEquals(30 * MB, kindBudgets(limits).budget)
    }
}
