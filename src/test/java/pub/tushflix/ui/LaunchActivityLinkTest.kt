package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LaunchActivityLinkTest {

    @Test
    fun linkOpensTheItemPageOrPlaysTheMedia() {
        assertEquals(ItemLink(7, null), itemLink("tushflix", "item", "7", null))
        assertEquals(ItemLink(7, 42), itemLink("tushflix", "item", "7", "42"))
        assertNull(itemLink("https", "item", "7", null))
        assertNull(itemLink("tushflix", "item", "0", "42"))
        assertNull(itemLink(null, null, null, null))
    }
}
