package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalKeysTest {

    @Test
    fun searchKeyTrimsLowercasesAndCollapsesSpaces() {
        assertEquals("search:the matrix", searchKey("  The  Matrix "))
    }

    @Test
    fun filterResultsKeyUsesDashForNull() {
        assertEquals("filter:movie:-:-:3:-", filterResultsKey("movie", null, null, 3, null))
        assertEquals("filter:serial:7:1080:-:eng", filterResultsKey("serial", 7, "1080", null, "eng"))
    }
}
