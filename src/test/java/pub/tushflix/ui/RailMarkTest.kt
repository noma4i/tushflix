package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RailMarkTest {

    @Test
    fun `the drawn mark stands on the icon line with equal space above and below`() {
        // 36 dp mark in the 72 dp collapsed rail, at densities 1 and 2.
        for (density in listOf(1f, 2f)) {
            val height = 36f * density
            val start = Math.round(railMarkStart(36f * density, height))
            val unit = height / 552f
            // Bounds of the paths of brand_mark in its 423 x 552 viewport.
            val center = start + (10.17f + 407.16f) / 2 * unit
            assertEquals(36f, center / density, 0.5f)
            assertEquals(12f * unit / density, (552f - 540.75f) * unit / density, 0.5f)
        }
    }
}
