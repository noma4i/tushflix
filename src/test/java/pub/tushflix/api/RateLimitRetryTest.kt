package pub.tushflix.api

import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RateLimitRetryTest {

    private val server = MockWebServer()
    private val waits = ArrayList<Long>()
    private val logs = ArrayList<String>()

    @Before
    fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)

    @After
    fun stop() = server.shutdown()

    @Test
    fun aRefusedRequestRepeatsAfterTheWaits() {
        server.enqueue(refusal())
        server.enqueue(refusal())
        server.enqueue(MockResponse().setBody("done"))

        client().newCall(request("/api/v1/watching/toggle?id=7", post = "x=1")).execute().use {
            assertEquals(200, it.code)
            assertEquals("done", it.body.string())
        }

        assertEquals(listOf(1_000L, 2_000L), waits)
        // Only these 3 requests: the address choice saw no failure and sent no probe.
        assertEquals(List(3) { "POST /api/v1/watching/toggle?id=7 x=1" }, sent())
        assertEquals(
            listOf(1_000, 2_000).map { "API 429: repeat in $it ms, /api/v1/watching/toggle" },
            logs,
        )
    }

    @Test
    fun theLastRefusalGoesOn() {
        repeat(4) { server.enqueue(refusal()) }

        client().newCall(request("/api/v1/items")).execute().use {
            assertEquals(429, it.code)
            assertEquals(REFUSAL_BODY, it.body.string())
        }

        assertEquals(listOf(1_000L, 2_000L, 4_000L), waits)
        assertEquals(List(4) { "GET /api/v1/items " }, sent())
    }

    @Test
    fun retryAfterSetsTheWait() {
        val cases = listOf("3" to 3_000L, "60" to 10_000L, "Thu, 24 Dec 2026 10:00:00 GMT" to 1_000L)
        for ((header, expected) in cases) {
            waits.clear()
            server.enqueue(refusal().setHeader("Retry-After", header))
            server.enqueue(MockResponse())

            client().newCall(request("/api/v1/items")).execute().close()

            assertEquals(header, listOf(expected), waits)
        }
    }

    @Test
    fun aCancelledCallStopsWaiting() {
        server.enqueue(refusal().setHeader("Retry-After", "10"))
        val waiting = CountDownLatch(1)
        val failed = CountDownLatch(1)
        val retry = RateLimitRetry(::waitUnlessCanceled, { waiting.countDown() })
        val call = client(retry).newCall(request("/api/v1/items"))

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = failed.countDown()
            override fun onResponse(call: Call, response: Response) = response.close()
        })
        assertTrue(waiting.await(5, TimeUnit.SECONDS))
        call.cancel()

        assertTrue(failed.await(1, TimeUnit.SECONDS))
        assertEquals(1, server.requestCount)
        assertEquals(0, retry.waitingRequests)
    }

    @Test
    fun theBackgroundWaitsByTheLastRefusal() {
        data class Case(val name: String, val waiting: Int, val since: Long?, val waited: Long, val left: Long)
        val cases = listOf(
            Case("no 429 yet", 0, null, 0, 0),
            Case("a request waits", 1, 100, 0, 5_000),
            Case("a request waits past the calm", 1, 8_000, 0, 5_000),
            Case("last 429 1 s ago", 0, 1_000, 0, 4_000),
            Case("last 429 5 s ago", 0, 5_000, 0, 0),
            Case("1 s of the cap left", 1, 100, 29_000, 1_000),
            Case("the cap is spent", 1, 100, 30_000, 0),
        )
        for (case in cases) {
            assertEquals(case.name, case.left, backgroundWaitMs(case.waiting, case.since, case.waited))
        }
    }

    @Test
    fun awaitQuietEndsWithTheLimitOrAfter30Seconds() {
        var now = 0L
        val pauses = ArrayList<Long>()
        var whileWaiting: List<Long> = emptyList()
        lateinit var retry: RateLimitRetry
        retry = RateLimitRetry(
            wait = { _, _ ->
                runBlocking { retry.awaitQuiet() }
                whileWaiting = pauses.toList()
                pauses.clear()
            },
            log = {},
            nowMs = { now },
            pause = {
                pauses.add(it)
                now += it
            },
        )
        server.enqueue(refusal())
        server.enqueue(MockResponse())

        client(retry).newCall(request("/api/v1/items")).execute().close()
        runBlocking { retry.awaitQuiet() }

        // The request still waits: the limit never ends, the background goes on after 30 s.
        assertEquals(List(60) { 500L }, whileWaiting)
        // Answered, but the 429 is 30 s old already.
        assertEquals(emptyList<Long>(), pauses)

        server.enqueue(refusal())
        server.enqueue(MockResponse())
        val calm = RateLimitRetry({ _, _ -> }, {}, { now }, { pauses.add(it); now += it })

        client(calm).newCall(request("/api/v1/items")).execute().close()
        runBlocking { calm.awaitQuiet() }

        assertEquals(List(10) { 500L }, pauses)
    }

    @Test
    fun noRequestStaysCountedAsWaiting() {
        val counts = ArrayList<Int>()
        lateinit var retry: RateLimitRetry
        retry = RateLimitRetry({ _, _ -> counts.add(retry.waitingRequests) }, {})

        server.enqueue(refusal())
        server.enqueue(MockResponse())
        client(retry).newCall(request("/api/v1/items")).execute().close()
        assertEquals(0, retry.waitingRequests)

        repeat(4) { server.enqueue(refusal()) }
        client(retry).newCall(request("/api/v1/items")).execute().close()
        assertEquals(0, retry.waitingRequests)

        assertEquals(List(4) { 1 }, counts)
    }

    private fun refusal() = MockResponse().setResponseCode(429).setBody(REFUSAL_BODY)

    private fun sent(): List<String> = List(server.requestCount) {
        val request = server.takeRequest()
        "${request.method} ${request.path} ${request.body.readUtf8()}"
    }

    /** The order of the app: the repeat first, then the address choice. */
    private fun client(retry: RateLimitRetry = RateLimitRetry({ _, ms -> waits.add(ms) }, log = { logs.add(it) })): OkHttpClient {
        val store = object : AddressStore {
            override fun load(): AddressChoice? = null
            override fun save(choice: AddressChoice) = Unit
        }
        val addresses = ApiAddresses(listOf(server.url("/")), OkHttpClient(), store, { 0L }, { 0L }, {})
        return OkHttpClient.Builder()
            .addInterceptor(retry)
            .addInterceptor(addresses)
            .addNetworkInterceptor(addresses.reachedMarker)
            .build()
    }

    private fun request(path: String, post: String? = null): Request {
        val builder = Request.Builder().url(server.url(path))
        if (post != null) builder.post(post.toRequestBody())
        return builder.build()
    }

    private companion object {
        const val REFUSAL_BODY = """{"status":429,"error":"Rate limit exceeded."}"""
    }
}
