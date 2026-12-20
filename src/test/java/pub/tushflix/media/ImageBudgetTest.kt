package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** The shared MediaLayer budget = video + images limits, its floor is 64 MB at most. */
class ImageBudgetTest {

    @Test
    fun budgetIsVideoPlusImages() {
        val (budget, minBudget) = sharedBudget(CacheLimits(videoBytes = 1 * GB, imagesBytes = 200 * MB))
        assertEquals(1 * GB + 200 * MB, budget)
        assertEquals(64 * MB, minBudget)
    }

    @Test
    fun smallBudgetIsItsOwnFloor() {
        val (budget, minBudget) = sharedBudget(CacheLimits(videoBytes = 0L, imagesBytes = 30 * MB))
        assertEquals(30 * MB, budget)
        assertEquals(30 * MB, minBudget)
    }

    @Test
    fun lowFreeSpaceGivesImagesOnly() {
        val limits = autoLimits(freeBytes = 0L, totalBytes = 8 * GB)
        assertEquals(30 * MB, sharedBudget(limits).first)
    }
}
