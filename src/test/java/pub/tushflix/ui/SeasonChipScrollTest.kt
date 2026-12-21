package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonChipScrollTest {

    @Test
    fun rowStartsOneChipBeforeTheSelected() {
        // First, middle and last season of 38.
        assertEquals(0, chipScrollTarget(0, 38))
        assertEquals(18, chipScrollTarget(19, 38))
        assertEquals(36, chipScrollTarget(37, 38))
        // A serial with 1 season.
        assertEquals(0, chipScrollTarget(0, 1))
    }
}
