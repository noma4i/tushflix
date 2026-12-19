package pub.tushflix.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageBudgetTest {

    private val mb = 1024L * 1024L

    @Test
    fun enoughFreeSpaceKeepsFullBudget() {
        assertEquals(200, cacheBudgetMb(300 * mb))
        assertEquals(200, cacheBudgetMb(5_000 * mb))
    }

    @Test
    fun lowFreeSpaceCutsBudget() {
        assertEquals(30, cacheBudgetMb(300 * mb - 1))
        assertEquals(30, cacheBudgetMb(0))
    }

    @Test
    fun streamUrlReturnsInputWhenCoreIsDown() = runBlocking {
        assertEquals("https://host/a.m3u8", MediaLayerSetup.streamUrl("https://host/a.m3u8"))
    }
}
