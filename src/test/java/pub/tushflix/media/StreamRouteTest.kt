package pub.tushflix.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StreamRouteTest {

    @Test
    fun proxyUrlHasLoopbackHost() {
        assertTrue(isProxyUrl("http://127.0.0.1:41234/v/abc.m3u8"))
        assertFalse(isProxyUrl("https://cdn.example.com/v/abc.m3u8"))
        assertFalse(isProxyUrl("not a url"))
    }

    @Test
    fun routeResultIsReturned() = runBlocking {
        assertEquals("http://127.0.0.1:1/x", routeUrl(true) { "http://127.0.0.1:1/x" })
    }

    @Test
    fun coreDownFailsWithoutDirectUrl() {
        var called = false
        try {
            runBlocking { routeUrl(false) { called = true; "direct" } }
            fail("core down must throw")
        } catch (e: IllegalStateException) {
            assertFalse(called)
        }
    }

    @Test
    fun routeErrorStaysFailure() {
        try {
            runBlocking { routeUrl(true) { throw java.io.IOException("route") } }
            fail("route error must throw")
        } catch (e: java.io.IOException) {
            assertEquals("route", e.message)
        }
    }
}
