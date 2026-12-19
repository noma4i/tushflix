package pub.tushflix.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.Item

class PlayerStartTest {

    private val item = Item(id = 1)
    private val hour = 60 * 60_000L
    private val now = 100 * hour

    @Test
    fun freshRowStartsPlayback() {
        assertTrue(shouldStartPlayback(started = false, item = item, fetchedAt = now - hour, now = now))
    }

    @Test
    fun rowFetched13HoursAgoDoesNotStart() {
        assertFalse(shouldStartPlayback(started = false, item = item, fetchedAt = now - 13 * hour, now = now))
    }

    @Test
    fun startedPlayerDoesNotRestart() {
        assertFalse(shouldStartPlayback(started = true, item = item, fetchedAt = now, now = now))
    }

    @Test
    fun noItemDoesNotStart() {
        assertFalse(shouldStartPlayback(started = false, item = null, fetchedAt = now, now = now))
    }
}
