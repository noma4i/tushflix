package pub.tushflix.media

import com.noma4i.medialayer.BodyReader
import com.noma4i.medialayer.FetchRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ForwardingSource
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

class MediaFetcherTest {

    private val server = MockWebServer()
    private val calls = CopyOnWriteArrayList<Call>()
    private val closedBodies = AtomicInteger()
    private val client = OkHttpClient.Builder()
        .eventListenerFactory { call ->
            calls.add(call)
            EventListener.NONE
        }
        .addInterceptor(Interceptor { chain -> countBodyClose(chain.proceed(chain.request())) })
        .build()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun countBodyClose(response: Response): Response {
        val origin = response.body
        val source = object : ForwardingSource(origin.source()) {
            override fun close() {
                closedBodies.incrementAndGet()
                super.close()
            }
        }.buffer()
        val counted = object : ResponseBody() {
            override fun contentType() = origin.contentType()
            override fun contentLength() = origin.contentLength()
            override fun source() = source
        }
        return response.newBuilder().body(counted).build()
    }

    private fun request(rangeStart: ULong? = null, rangeEnd: ULong? = null) =
        FetchRequest(server.url("/v").toString(), emptyMap(), rangeStart, rangeEnd)

    private suspend fun BodyReader.readAll(): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) out.write(nextChunk() ?: break)
        return out.toByteArray()
    }

    private suspend fun awaitClosed(count: Int) {
        withTimeout(5_000) { while (closedBodies.get() < count) delay(20) }
    }

    @Test
    fun clientProviderIsAskedOnceAtTheFirstFetch() = runBlocking {
        val asked = AtomicInteger()
        val fetcher = HttpFetcher {
            asked.incrementAndGet()
            client
        }
        assertEquals(0, asked.get())
        repeat(2) {
            server.enqueue(MockResponse().setBody("a"))
            withTimeout(5_000) { fetcher.fetch(request()).body.release() }
        }
        assertEquals(1, asked.get())
    }

    @Test
    fun cancelWhileHeadersDelayedCancelsCall() = runBlocking {
        server.enqueue(MockResponse().setBody("late").setHeadersDelay(10, TimeUnit.SECONDS))
        val fetch = CoroutineScope(Dispatchers.IO).async { HttpFetcher(client).fetch(request()) }
        server.takeRequest(5, TimeUnit.SECONDS)
        withTimeout(5_000) { fetch.cancelAndJoin() }
        assertEquals(1, calls.size)
        assertTrue(calls.single().isCanceled())
    }

    @Test
    fun releaseDuringSlowBodyCancelsCallAndClosesResponseOnce() = runBlocking {
        server.enqueue(MockResponse().setBody("x".repeat(100_000)).throttleBody(1024, 1, TimeUnit.SECONDS))
        val response = withTimeout(5_000) { HttpFetcher(client).fetch(request()) }
        response.body.release()
        response.body.release()
        assertTrue(calls.single().isCanceled())
        awaitClosed(1)
        delay(200)
        assertEquals(1, closedBodies.get())
        assertNull(withTimeout(5_000) { response.body.nextChunk() })
    }

    @Test
    fun cancellingABlockedNextChunkCancelsCall() = runBlocking {
        server.enqueue(MockResponse().setBody("x".repeat(100_000)).throttleBody(10, 1, TimeUnit.SECONDS))
        val response = withTimeout(5_000) { HttpFetcher(client).fetch(request()) }
        response.body.nextChunk()
        val read = CoroutineScope(Dispatchers.IO).async { response.body.nextChunk() }
        delay(200)
        withTimeout(5_000) { read.cancelAndJoin() }
        assertTrue(calls.single().isCanceled())
        response.body.release()
        awaitClosed(1)
    }

    @Test
    fun bodyEndsWithNullAndFreesTheResponseWithoutRelease() = runBlocking {
        val payload = ByteArray(300_000) { (it % 251).toByte() }
        server.enqueue(MockResponse().setBody(Buffer().write(payload)))
        val response = withTimeout(5_000) { HttpFetcher(client).fetch(request()) }
        assertTrue(payload.contentEquals(withTimeout(5_000) { response.body.readAll() }))
        assertNull(response.body.nextChunk())
        awaitClosed(1)
        response.body.release()
        response.body.release()
        assertEquals(1, closedBodies.get())
    }

    @Test
    fun truncatedBodyFailsInsteadOfEndingQuietly() = runBlocking {
        server.enqueue(
            MockResponse().setBody("x".repeat(50_000)).setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        val response = withTimeout(5_000) { HttpFetcher(client).fetch(request()) }
        val failure = runCatching { withTimeout(5_000) { response.body.readAll() } }.exceptionOrNull()
        assertTrue(failure.toString(), failure is com.noma4i.medialayer.MediaException.Fetch)
        response.body.release()
    }

    /** Core model: 2 download slots, each fetch is read to the end, then released, then the slot frees. */
    @Test
    fun tenParallelFetchesThroughTwoSlotsAllComplete() = runBlocking {
        val sizes = listOf(50_000, 120_000, 500_000)
        val variants = listOf("length", "chunked", "gzip")
        val expected = (0 until 10).map { index ->
            ByteArray(sizes[index % sizes.size]) { ((it + index) % 251).toByte() }.also { payload ->
                server.enqueue(mockResponse(variants[index % variants.size], payload))
            }
        }
        val fetcher = HttpFetcher(client)
        val slots = Semaphore(2)
        val running = AtomicInteger()
        val peak = AtomicInteger()
        val received = withTimeout(30_000) {
            (0 until 10).map {
                async(Dispatchers.Default) {
                    slots.withPermit {
                        peak.accumulateAndGet(running.incrementAndGet()) { a, b -> maxOf(a, b) }
                        val response = fetcher.fetch(request())
                        try {
                            response.body.readAll()
                        } finally {
                            response.body.release()
                            running.decrementAndGet()
                        }
                    }
                }
            }.awaitAll()
        }
        assertEquals(10, received.size)
        assertEquals(expected.map { it.size }.sorted(), received.map { it.size }.sorted())
        assertTrue(peak.get() <= 2)
        awaitClosed(10)
    }

    private fun mockResponse(variant: String, payload: ByteArray): MockResponse = when (variant) {
        "chunked" -> MockResponse().setChunkedBody(Buffer().write(payload), 8192)
        "gzip" -> {
            val packed = Buffer()
            GzipSink(packed).buffer().use { it.write(payload) }
            MockResponse().setHeader("Content-Encoding", "gzip").setBody(packed)
        }
        else -> MockResponse().setBody(Buffer().write(payload))
    }

    /**
     * Coil shares Network.client and parks its calls in MediaLayerInterceptor while the core fetches.
     * With the per-host limit of the shared dispatcher reached, a fetch queued there never starts.
     */
    private fun parkedHostClient(): OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequestsPerHost = 2 })
        .build()

    private fun parkOuterCalls(shared: OkHttpClient, inside: () -> Unit): List<Call> {
        val outer = shared.newBuilder()
            .addInterceptor(Interceptor { chain ->
                inside()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ByteArray(0).toResponseBody()).build()
            })
            .build()
        return (0 until 2).map {
            outer.newCall(Request.Builder().url(server.url("/outer")).build()).also { call ->
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) = Unit
                    override fun onResponse(call: Call, response: Response) = response.close()
                })
            }
        }
    }

    @Test
    fun enqueueOnTheSharedDispatcherStarvesBehindParkedCalls() = runBlocking {
        val shared = parkedHostClient()
        server.enqueue(MockResponse().setBody("a"))
        val parked = java.util.concurrent.CountDownLatch(2)
        val done = java.util.concurrent.CountDownLatch(1)
        val outer = parkOuterCalls(shared) { parked.countDown(); done.await(10, TimeUnit.SECONDS) }
        assertTrue(parked.await(5, TimeUnit.SECONDS))
        val inner = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { continuation ->
                val call = shared.newCall(Request.Builder().url(server.url("/v")).build())
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) = continuation.resume(null)
                    override fun onResponse(call: Call, response: Response) = continuation.resume(response.also { it.close() })
                })
            }
        }
        done.countDown()
        outer.forEach { it.cancel() }
        assertNull("a fetch queued behind parked calls must not start", inner)
    }

    @Test
    fun fetchStartsWhileSharedDispatcherHostIsFullOfParkedCalls() = runBlocking {
        val shared = parkedHostClient()
        server.enqueue(MockResponse().setBody("a".repeat(70_000)))
        val parked = java.util.concurrent.CountDownLatch(2)
        val done = java.util.concurrent.CountDownLatch(1)
        val outer = parkOuterCalls(shared) { parked.countDown(); done.await(10, TimeUnit.SECONDS) }
        assertTrue(parked.await(5, TimeUnit.SECONDS))
        val bytes = try {
            withTimeout(5_000) {
                val response = HttpFetcher(shared).fetch(request())
                try {
                    response.body.readAll()
                } finally {
                    response.body.release()
                }
            }
        } finally {
            done.countDown()
            outer.forEach { it.cancel() }
        }
        assertEquals(70_000, bytes.size)
    }

    private val playlist = "#EXTM3U\n" + "#EXTINF:10.0,\nsegment.ts\n".repeat(200)

    /** Fetch with the headers of the core; returns the response headers (lower case names) and the body text. */
    private suspend fun fetchAsCore(
        path: String,
        rangeStart: ULong? = null,
        encodingName: String = "Accept-Encoding",
    ): Pair<Map<String, String>, String> {
        val headers = mapOf(encodingName to "identity", "User-Agent" to "core")
        val response = withTimeout(5_000) {
            HttpFetcher(client).fetch(FetchRequest(server.url(path).toString(), headers, rangeStart, null))
        }
        val body = withTimeout(5_000) { response.body.readAll() }.decodeToString()
        response.body.release()
        return response.headers.mapKeys { it.key.lowercase() } to body
    }

    @Test
    fun gzipPlaylistArrivesAsPlainTextWithoutCompressionHeaders() = runBlocking {
        val cases = listOf(
            "/hls/index.m3u8" to "Accept-Encoding",
            "/hls/index.m3u8?token=a.ts" to "accept-encoding",
        )
        cases.forEach { (path, encodingName) ->
            server.enqueue(mockResponse("gzip", playlist.encodeToByteArray()))
            val (headers, body) = fetchAsCore(path, encodingName = encodingName)
            val sent = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals(path, "gzip", sent.getHeader("Accept-Encoding"))
            assertEquals(path, "core", sent.getHeader("User-Agent"))
            assertEquals(path, playlist, body)
            assertNull(path, headers["content-encoding"])
            assertNull(path, headers["content-length"])
        }
    }

    @Test
    fun plainPlaylistFromAnOriginWithoutGzipStaysWhole() = runBlocking {
        server.enqueue(MockResponse().setBody(playlist))
        val (headers, body) = fetchAsCore("/index.m3u8")
        assertEquals(playlist, body)
        assertEquals(playlist.length.toString(), headers["content-length"])
    }

    @Test
    fun otherRequestsKeepTheHeadersOfTheCore() = runBlocking {
        val cases = listOf(
            Triple("/segment.ts", null, null),
            Triple("/poster.jpg?from=index.m3u8", null, null),
            Triple("/index.m3u8", 10UL, "bytes=10-"),
        )
        cases.forEach { (path, rangeStart, range) ->
            server.enqueue(MockResponse().setBody("a"))
            fetchAsCore(path, rangeStart)
            val sent = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals(path, "identity", sent.getHeader("Accept-Encoding"))
            assertEquals(path, range, sent.getHeader("Range"))
        }
    }

    @Test
    fun rangeHeaderSentWhenRangeStartSet() = runBlocking {
        server.enqueue(MockResponse().setBody("a"))
        server.enqueue(MockResponse().setBody("b"))
        withTimeout(5_000) { HttpFetcher(client).fetch(request(10UL, null)).body.release() }
        withTimeout(5_000) { HttpFetcher(client).fetch(request(10UL, 19UL)).body.release() }
        assertEquals("bytes=10-", server.takeRequest().getHeader("Range"))
        assertEquals("bytes=10-19", server.takeRequest().getHeader("Range"))
    }
}
