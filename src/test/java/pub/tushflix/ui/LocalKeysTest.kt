package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalKeysTest {

    @Test
    fun searchKeyTrimsLowercasesAndCollapsesSpaces() {
        assertEquals("search:the matrix", searchKey("  The  Matrix "))
    }

    @Test
    fun everySearchFieldHasItsOwnKeyPrefix() {
        listOf(
            SearchField.TITLE to "search:nolan",
            SearchField.DIRECTOR to "search-director:nolan",
            SearchField.CAST to "search-cast:nolan",
        ).forEach { (field, key) -> assertEquals(key, searchKey(" Nolan ", field)) }
    }

    @Test
    fun filterResultsKeyUsesDashForNull() {
        assertEquals("filter:movie:-:-:3:-", filterResultsKey("movie", null, null, 3, null))
        assertEquals("filter:serial:7:1080:-:eng", filterResultsKey("serial", 7, "1080", null, "eng"))
    }
}
