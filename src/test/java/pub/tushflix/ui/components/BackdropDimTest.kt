package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class BackdropDimTest {
    @Test
    fun `page 1 is not dimmed`() {
        assertEquals(0f, backdropDim(scroll = 0, distance = 800), 0f)
        assertEquals(0f, backdropDim(scroll = -40, distance = 800), 0f)
    }

    @Test
    fun `half way gives half of the dim`() {
        assertEquals(0.44f, backdropDim(scroll = 400, distance = 800), 0.0001f)
    }

    @Test
    fun `first section at the top gives the full dim`() {
        assertEquals(0.88f, backdropDim(scroll = 800, distance = 800), 0.0001f)
    }

    @Test
    fun `further sections keep the full dim`() {
        assertEquals(0.88f, backdropDim(scroll = 3_000, distance = 800), 0.0001f)
    }

    @Test
    fun `no sections means no dim`() {
        assertEquals(0f, backdropDim(scroll = 200, distance = 0), 0f)
    }
}
