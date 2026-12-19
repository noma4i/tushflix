package pub.tushflix.media

import android.content.Context
import android.content.ContextWrapper
import coil.decode.DataSource
import coil.fetch.SourceResult
import coil.request.Options
import com.noma4i.medialayer.ImageFetchResult
import com.noma4i.medialayer.ImageOrigin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MediaLayerImageFetcherTest {

    private val context: Context = ContextWrapper(null)

    private fun create(url: String, bytes: ImageBytesSource) =
        MediaLayerImageFetcher(url, Options(context), bytes)

    @Test
    fun handlesHttpAndHttpsOnly() {
        assertTrue(isRemoteScheme("http"))
        assertTrue(isRemoteScheme("https"))
        assertFalse(isRemoteScheme("file"))
        assertFalse(isRemoteScheme("content"))
        assertFalse(isRemoteScheme("android.resource"))
        assertFalse(isRemoteScheme(null))
    }

    @Test
    fun fetchReturnsCoreBytes() = runBlocking {
        val payload = byteArrayOf(1, 2, 3, 4)
        var asked: String? = null
        val fetcher = create("https://a.test/p.jpg") { url ->
            asked = url
            ImageFetchResult(payload, ImageOrigin.CACHE)
        }
        val result = fetcher.fetch() as SourceResult
        assertEquals("https://a.test/p.jpg", asked)
        assertEquals(DataSource.DISK, result.dataSource)
        assertArrayEquals(payload, result.source.source().readByteArray())
    }

    @Test
    fun networkOriginIsNetworkSource() = runBlocking {
        val fetcher = create("https://a.test/p.jpg") { ImageFetchResult(byteArrayOf(9), ImageOrigin.NETWORK) }
        assertEquals(DataSource.NETWORK, (fetcher.fetch() as SourceResult).dataSource)
    }

    @Test
    fun coreErrorThrows() = runBlocking {
        val fetcher = create("https://a.test/p.jpg") { throw java.io.IOException("core failed") }
        try {
            fetcher.fetch()
            fail("expected exception")
        } catch (e: java.io.IOException) {
            assertEquals("core failed", e.message)
        }
    }

    @Test
    fun coreDownThrows() = runBlocking {
        val fetcher = create("https://a.test/p.jpg") { null }
        try {
            fetcher.fetch()
            fail("expected exception")
        } catch (e: IllegalStateException) {
            assertNotNull(e.message)
        }
    }
}
