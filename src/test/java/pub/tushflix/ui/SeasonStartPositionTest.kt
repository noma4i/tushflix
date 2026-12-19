package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonStartPositionTest {

    @Test
    fun startFocusRule() {
        // Nothing watched: season 1, episode 1.
        assertEquals(0 to 0, pickStartPosition(listOf(listOf(false, false), listOf(false))))
        // Last watched season is 2; first unwatched episode in it.
        assertEquals(1 to 2, pickStartPosition(listOf(listOf(true, true), listOf(true, true, false, false), listOf(false))))
        // A gap inside the season: first unwatched, not the one after the last watched.
        assertEquals(0 to 1, pickStartPosition(listOf(listOf(true, false, true), listOf(false))))
        // Last watched season fully watched: episode 1 of the next season.
        assertEquals(1 to 0, pickStartPosition(listOf(listOf(true, true), listOf(false, false))))
        // Everything watched: stay on the last season, episode 1.
        assertEquals(1 to 0, pickStartPosition(listOf(listOf(true), listOf(true, true))))
        // No seasons: safe default.
        assertEquals(0 to 0, pickStartPosition(emptyList()))
    }
}
