package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusScaleTest {

    private data class Size(val width: Int, val height: Int, val scale: Float)

    /** Room = card_spacing of 1080p (6 dp). */
    @Test
    fun theFocusedViewGrowsNoMoreThanTheGapAroundIt() {
        val room = 12
        listOf(
            Size(280, 570, 1.0421f),
            Size(420, 236, 1.05f),
            Size(640, 360, 1.0375f),
            Size(0, 0, 1.05f),
        ).forEach { case ->
            val scale = focusScale(case.width, case.height, room)
            val name = "${case.width}x${case.height}"
            assertEquals(name, case.scale, scale, 0.0001f)
            assertTrue(name, scale <= FOCUS_SCALE)
            assertTrue("$name width", case.width * (scale - 1f) / 2f <= room + 0.001f)
            assertTrue("$name height", case.height * (scale - 1f) / 2f <= room + 0.001f)
        }
    }
}
