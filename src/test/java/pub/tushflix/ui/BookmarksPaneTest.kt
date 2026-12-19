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

    @Test
    fun storedCountWinsOverServerCount() {
        assertEquals(1, folderCountText(1, 2))
    }

    @Test
    fun emptyStoredListShowsZero() {
        assertEquals(0, folderCountText(0, 5))
    }

    @Test
    fun serverCountIsUsedWhenNeverFetched() {
        assertEquals(2, folderCountText(null, 2))
    }

    @Test
    fun noCountAtAll() {
        assertEquals(null, folderCountText(null, null))
    }
}
