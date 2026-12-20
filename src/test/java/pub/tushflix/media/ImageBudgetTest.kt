package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** Shared ceiling = video + images, floor 64 MB at most, one budget per kind (1 byte at least). */
class ImageBudgetTest {

    @Test
    fun budgetIsVideoPlusImages() {
        val b = kindBudgets(CacheLimits(videoBytes = 1 * GB, imagesBytes = 200 * MB))
        assertEquals(1 * GB + 200 * MB, b.budget)
        assertEquals(64 * MB, b.minBudget)
        assertEquals(200 * MB, b.imageBudget)
        assertEquals(1 * GB, b.videoBudget)
    }

    @Test
    fun smallBudgetIsItsOwnFloor() {
        val b = kindBudgets(CacheLimits(videoBytes = 0L, imagesBytes = 30 * MB))
        assertEquals(30 * MB, b.budget)
        assertEquals(30 * MB, b.minBudget)
        assertEquals(30 * MB, b.imageBudget)
        assertEquals(1L, b.videoBudget)
    }

    @Test
    fun lowFreeSpaceGivesImagesOnly() {
        val limits = autoLimits(freeBytes = 0L, totalBytes = 8 * GB)
        assertEquals(30 * MB, kindBudgets(limits).budget)
    }
}
