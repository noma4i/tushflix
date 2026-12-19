package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.data.paneKey

class BookmarksPaneTest {

    @Test
    fun paneKeyNamesTheFolderList() {
        assertEquals("bookmark:7", paneKey(7))
    }

    @Test
    fun emptyPaneSwapsToAnyFolder() {
        assertTrue(shouldSwapPane(null, 3))
    }

    @Test
    fun otherFolderSwaps() {
        assertTrue(shouldSwapPane(3, 4))
    }

    @Test
    fun sameFolderStays() {
        assertFalse(shouldSwapPane(3, 3))
    }
}
