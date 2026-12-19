package pub.tushflix.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.Item

class PlayerStartTest {

    private val item = Item(id = 1)

    @Test
    fun firstItemStartsPlayback() {
        assertTrue(shouldStartPlayback(started = false, item = item))
    }

    @Test
    fun laterItemDoesNotRestart() {
        assertFalse(shouldStartPlayback(started = true, item = item))
    }

    @Test
    fun noItemDoesNotStart() {
        assertFalse(shouldStartPlayback(started = false, item = null))
    }
}
