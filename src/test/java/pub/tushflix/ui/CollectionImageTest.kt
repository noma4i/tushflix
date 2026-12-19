package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.model.Posters

class CollectionImageTest {

    @Test
    fun mediumWinsOverBigAndSmall() {
        assertEquals("m", collectionImage(Posters(small = "s", medium = "m", big = "b")))
    }

    @Test
    fun blankMediumFallsBackToBig() {
        assertEquals("b", collectionImage(Posters(small = "s", medium = "", big = "b")))
        assertEquals("b", collectionImage(Posters(small = "s", medium = null, big = "b")))
    }

    @Test
    fun blankMediumAndBigFallBackToSmall() {
        assertEquals("s", collectionImage(Posters(small = "s", medium = " ", big = "")))
    }

    @Test
    fun allBlankOrNullGivesNull() {
        assertNull(collectionImage(Posters(small = "", medium = "", big = "")))
        assertNull(collectionImage(Posters(small = null, medium = null, big = null)))
        assertNull(collectionImage(null))
    }
}
