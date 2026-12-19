package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DimClockTest {
    @Test
    fun `no move means no dim`() {
        assertFalse(DimClock().isDimmed(1_000))
    }

    @Test
    fun `single move is not dimmed`() {
        val clock = DimClock().apply { onMove(1_000) }
        assertFalse(clock.isDimmed(1_000))
        assertFalse(clock.isDimmed(1_100))
    }

    @Test
    fun `two moves 300 ms apart dim from the 2nd`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_300)
        }
        assertTrue(clock.isDimmed(1_300))
    }

    @Test
    fun `two moves 800 ms apart do not dim`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_800)
        }
        assertFalse(clock.isDimmed(1_800))
    }

    @Test
    fun `dim holds until 500 ms after the last move`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_300)
        }
        assertTrue(clock.isDimmed(1_799))
        assertFalse(clock.isDimmed(1_801))
    }

    @Test
    fun `held key every 50 ms stays dimmed`() {
        val clock = DimClock()
        var t = 1_000L
        repeat(40) {
            clock.onMove(t)
            if (it > 0) assertTrue(clock.isDimmed(t))
            t += 50
        }
    }

    @Test
    fun `leave restores at once`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_300)
        }
        clock.onLeave()
        assertFalse(clock.isDimmed(1_301))
    }

    @Test
    fun `remaining counts down to the end of the dim`() {
        val clock = DimClock().apply {
            onMove(1_000)
            onMove(1_300)
        }
        assertEquals(400L, clock.remainingMs(1_400))
        assertEquals(0L, clock.remainingMs(1_800))
    }
}
