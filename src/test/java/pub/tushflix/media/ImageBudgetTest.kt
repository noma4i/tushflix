package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageBudgetTest {

    private val mb = 1024L * 1024L

    @Test
    fun enoughFreeSpaceKeepsFullBudget() {
        assertEquals(100, imageBudgetMb(300 * mb))
        assertEquals(100, imageBudgetMb(5_000 * mb))
    }

    @Test
    fun lowFreeSpaceCutsBudget() {
        assertEquals(30, imageBudgetMb(300 * mb - 1))
        assertEquals(30, imageBudgetMb(0))
    }
}
