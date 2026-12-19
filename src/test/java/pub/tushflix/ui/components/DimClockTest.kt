package pub.tushflix.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DimClockTest {
    @Test
    fun `no move means no dim`() {
        assertFalse(DimClock().isDimmed(1_000))
    }

    @Test
    fun `move dims`() {
        val clock = DimClock().apply { onMove(1_000) }
        assertTrue(clock.isDimmed(1_000))
    }

    @Test
    fun `249 ms after the move stays dimmed`() {
        val clock = DimClock().apply { onMove(1_000) }
        assertTrue(clock.isDimmed(1_249))
    }

    @Test
    fun `251 ms after the last move is not dimmed`() {
        val clock = DimClock().apply { onMove(1_000) }
        assertFalse(clock.isDimmed(1_251))
    }

    @Test
    fun `repeated moves extend the dim`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_200)
            onMove(1_400)
        }
        assertTrue(clock.isDimmed(1_600))
        assertFalse(clock.isDimmed(1_651))
    }

    @Test
    fun `leave restores at once`() {
        val clock = DimClock().apply { onMove(1_000) }
        clock.onLeave()
        assertFalse(clock.isDimmed(1_001))
    }

    @Test
    fun `remaining counts down to the end of the dim`() {
        val clock = DimClock().apply { onMove(1_000) }
        assertTrue(clock.remainingMs(1_100) == 150L)
        assertTrue(clock.remainingMs(1_300) == 0L)
    }
}
