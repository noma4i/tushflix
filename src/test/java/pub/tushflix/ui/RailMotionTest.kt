package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RailMotionTest {

    private val header = HeaderSize(height = 30, top = 32, bottom = 8)

    @Test
    fun `progress maps to width, header size and alpha`() {
        val cases = mapOf(
            0f to RailFrame(144, HeaderSize(0, 0, 0), 0f),
            0.5f to RailFrame(304, HeaderSize(15, 16, 4), 0.5f),
            1f to RailFrame(464, header, 1f),
        )
        cases.forEach { (progress, frame) -> assertEquals(frame, railFrame(progress, 144, 464, header)) }
    }

    @Test
    fun `reversal in the middle starts at the current value and takes the remaining time`() {
        assertEquals(RailMove(0f, 1f, 220), railMove(0f, expand = true))
        assertEquals(RailMove(0.25f, 0f, 55), railMove(0.25f, expand = false))
        assertEquals(RailMove(0.25f, 1f, 165), railMove(0.25f, expand = true))
    }

    @Test
    fun `badge pill and dot trade places with the progress`() {
        assertEquals(BadgeAlphas(pill = 0f, dot = 1f), badgeAlphas(presence = 1f, progress = 0f))
        assertEquals(BadgeAlphas(pill = 1f, dot = 0f), badgeAlphas(presence = 1f, progress = 1f))
        assertEquals(BadgeAlphas(pill = 0f, dot = 0f), badgeAlphas(presence = 0f, progress = 0.5f))
    }
}
