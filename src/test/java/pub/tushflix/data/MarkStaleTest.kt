package pub.tushflix.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkStaleTest {

    private val now = 200_000_000L

    @Test
    fun markedListIsStaleForEveryTtl() {
        listOf(Ttl.WATCHING, Ttl.HISTORY, Ttl.ITEM, Ttl.SIMILAR).forEach { ttl ->
            assertTrue("ttl $ttl", isStale(0L, now, ttl))
        }
    }

    @Test
    fun freshListIsNotStale() {
        assertFalse(isStale(now - 1, now, Ttl.WATCHING))
    }
}
