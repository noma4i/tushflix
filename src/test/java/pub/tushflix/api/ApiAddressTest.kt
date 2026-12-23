package pub.tushflix.api

import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ApiAddressTest {

    private val servers = ArrayList<MockWebServer>()
    private var wall = 1_000_000_000L
    private var mono = 0L
    private val logs = ArrayList<String>()
    private val store = object : AddressStore {
        var saved: AddressChoice? = null
        override fun load() = saved
        override fun save(choice: AddressChoice) {
            saved = choice
        }
    }

    @After
    fun stop() = servers.forEach { it.shutdown() }

    @Test
    fun `a refused address moves GET and POST to the next one and the choice stays`() {
        for (post in listOf(false, true)) {
            store.saved = null
            val second = Server()
            val client = client(refused(), second.url, refused())

            assertEquals(200, client.status("/api/v1/first?a=1", post))
            assertEquals(200, client.status("/api/v1/next"))

            assertEquals(listOf("GET $PROBE", "${if (post) "POST" else "GET"} /api/v1/first?a=1", "GET /api/v1/next"), second.seen())
        }
        assertEquals(List(2) { "API address: http, rank 1" }, logs)
    }

    @Test
    fun `a dropped request repeats only as a GET without toggle`() {
        val cases = listOf(
            Triple("/api/v1/items", false, true),
            Triple("/api/v1/items", true, false),
            Triple("/api/v1/watching/toggle", false, false),
            Triple("/api/v1/watching/togglewatchlist", false, false),
        )
        for ((path, post, repeats) in cases) {
            store.saved = null
            val first = Server(probe = ::dropped) { dropped() }
            val second = Server()
            val client = client(first.url, second.url, refused())

            if (repeats) {
                assertEquals(200, client.status(path, post))
            } else {
                assertThrows(IOException::class.java) { client.status(path, post) }
            }
            client.status("/api/v1/next")

            val method = if (post) "POST" else "GET"
            val repeated = if (repeats) listOf("$method $path") else emptyList()
            assertEquals(listOf("$method $path", "GET $PROBE"), first.seen())
            assertEquals(listOf("GET $PROBE") + repeated + "GET /api/v1/next", second.seen())
        }
    }

    @Test
    fun `an address that answers its probe stays and repeats the request`() {
        var drop = true
        var down = false
        val first = Server { if (drop || down) dropped().also { drop = false } else MockResponse() }
        val client = client(first.url, refused(), refused())

        assertEquals(200, client.status("/api/v1/items"))
        assertEquals(listOf("GET /api/v1/items", "GET $PROBE", "GET /api/v1/items"), first.seen())

        down = true
        mono += 29_999
        assertThrows(IOException::class.java) { client.status("/api/v1/items") }

        assertEquals(0, first.seen().count { it == "GET $PROBE" })
        assertEquals(null, store.saved)
        assertEquals(emptyList<String>(), logs)
    }

    @Test
    fun `answers of the API cause no probe`() {
        for (code in listOf(401, 404, 503)) {
            val first = Server { MockResponse().setResponseCode(code) }
            val second = Server()

            assertEquals(code, client(first.url, second.url, refused()).status("/api/v1/items"))

            assertEquals(listOf("GET /api/v1/items"), first.seen())
            assertEquals(emptyList<String>(), second.seen())
        }
    }

    @Test
    fun `a web page or a redirect to another host is a failure`() {
        val foreign = listOf(
            MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody("<html></html>"),
            MockResponse().setResponseCode(302).setHeader("Location", "http://localhost:1/login"),
        )
        for (answer in foreign) {
            store.saved = null
            val first = Server(probe = { answer }) { answer }
            val second = Server()
            val client = client(first.url, second.url, refused()).newBuilder().followRedirects(false).build()

            assertEquals(200, client.status("/api/v1/items"))

            assertEquals(listOf("GET $PROBE", "GET /api/v1/items"), second.seen())
        }
    }

    @Test
    fun `when nobody answers the first error returns and the next selection waits 30 s`() {
        val second = Server(probe = { MockResponse().setResponseCode(500) })
        val client = client(refused(), second.url, refused())

        assertThrows(ConnectException::class.java) { client.status("/api/v1/items") }
        mono += 29_999
        assertThrows(ConnectException::class.java) { client.status("/api/v1/items") }
        assertEquals(listOf("GET $PROBE"), second.seen())

        mono += 1
        assertThrows(ConnectException::class.java) { client.status("/api/v1/items") }
        assertEquals(listOf("GET $PROBE"), second.seen())
    }

    @Test
    fun `8 parallel failures make 1 selection`() {
        val second = Server(probe = { unauthorized().setHeadersDelay(500, TimeUnit.MILLISECONDS) })
        val client = client(refused(), second.url, refused())
        val statuses = LinkedBlockingQueue<Int>()

        val calls = List(8) { thread { statuses.put(client.status("/api/v1/items")) } }
        calls.forEach { it.join(10_000) }

        assertEquals(List(8) { 200 }, statuses.toList())
        val seen = second.seen()
        assertEquals(1, seen.count { it == "GET $PROBE" })
        assertEquals(9, seen.size)
    }

    @Test
    fun `the stored choice holds for 24 h and then rank 0 is current again`() {
        var down = true
        val first = Server(probe = { if (down) dropped() else unauthorized() }) {
            if (down) dropped() else MockResponse()
        }
        val second = Server()
        client(first.url, second.url, refused()).status("/api/v1/a")
        down = false
        first.seen()
        second.seen()

        wall += 24 * 60 * 60_000L - 1
        val restarted = client(first.url, second.url, refused())
        restarted.status("/api/v1/b")
        wall += 1
        restarted.status("/api/v1/c")

        assertEquals(listOf("GET /api/v1/b"), second.seen())
        assertEquals(listOf("GET /api/v1/c"), first.seen())
    }

    @Test
    fun `a cancelled call stops waiting for the selection`() {
        val second = Server(probe = { unauthorized().setHeadersDelay(3, TimeUnit.SECONDS) })
        val client = client(refused(), second.url, refused())
        val failed = CountDownLatch(1)
        val call = client.newCall(request("/api/v1/items"))

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = failed.countDown()
            override fun onResponse(call: Call, response: Response) = response.close()
        })
        second.requests.poll(5, TimeUnit.SECONDS)
        call.cancel()

        assertTrue(failed.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun `the address with the dot keeps it`() {
        val addresses = addresses(API_ADDRESSES)

        val moved = addresses.addressed("https://cdn-service.online/api/v1/items?page=1".toHttpUrl(), 2)

        assertEquals("http://cdn-service.online./api/v1/items?page=1", moved.toString())
    }

    private inner class Server(
        probe: () -> MockResponse = { unauthorized() },
        answer: () -> MockResponse = { MockResponse().setBody("{}") },
    ) {
        val requests = LinkedBlockingQueue<String>()
        private val server = MockWebServer()
        val url: HttpUrl

        init {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.put("${request.method} ${request.path}")
                    return if (request.path == PROBE) probe() else answer()
                }
            }
            server.start(InetAddress.getByName(LOOPBACK), 0)
            servers.add(server)
            url = "http://$LOOPBACK:${server.port}".toHttpUrl()
        }

        /** The requests since the last call. */
        fun seen(): List<String> = ArrayList<String>().also { requests.drainTo(it) }
    }

    private fun unauthorized() = MockResponse().setResponseCode(401).setBody("""{"status":401}""")

    private fun dropped() = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

    /** An address where nothing listens. */
    private fun refused(): HttpUrl {
        val port = ServerSocket(0, 1, InetAddress.getByName(LOOPBACK)).use { it.localPort }
        return "http://$LOOPBACK:$port".toHttpUrl()
    }

    private fun addresses(list: List<HttpUrl>) =
        ApiAddresses(list, OkHttpClient(), store, { wall }, { mono }, { logs.add(it) })

    /** Requests are built on the first address, as the app builds them on its base URL. */
    private fun client(vararg list: HttpUrl): OkHttpClient {
        base = list.first()
        val addresses = addresses(list.toList())
        return OkHttpClient.Builder()
            .addInterceptor(addresses)
            .addNetworkInterceptor(addresses.reachedMarker)
            .build()
    }

    private lateinit var base: HttpUrl

    private fun request(path: String, post: Boolean = false): Request {
        val builder = Request.Builder().url(base.resolve(path)!!)
        if (post) builder.post("x".toRequestBody())
        return builder.build()
    }

    private fun OkHttpClient.status(path: String, post: Boolean = false): Int =
        newCall(request(path, post)).execute().use { it.code }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val PROBE = "/api/v1/genres"
    }
}
