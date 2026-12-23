package pub.tushflix.api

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
        val retry = RateLimitRetry(::waitUnlessCanceled) { waiting.countDown() }
        val call = client(retry).newCall(request("/api/v1/items"))

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = failed.countDown()
            override fun onResponse(call: Call, response: Response) = response.close()
        })
        assertTrue(waiting.await(5, TimeUnit.SECONDS))
        call.cancel()

        assertTrue(failed.await(1, TimeUnit.SECONDS))
        assertEquals(1, server.requestCount)
    }

    private fun refusal() = MockResponse().setResponseCode(429).setBody(REFUSAL_BODY)

    private fun sent(): List<String> = List(server.requestCount) {
        val request = server.takeRequest()
        "${request.method} ${request.path} ${request.body.readUtf8()}"
    }

    /** The order of the app: the repeat first, then the address choice. */
    private fun client(retry: RateLimitRetry = RateLimitRetry({ _, ms -> waits.add(ms) }, { logs.add(it) })): OkHttpClient {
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
