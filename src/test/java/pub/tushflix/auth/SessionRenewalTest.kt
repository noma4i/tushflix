package pub.tushflix.auth

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.api.OauthRepository
import pub.tushflix.api.installSessionRenewal
import pub.tushflix.data.TokenStorage
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Session renewal against a fake OAuth + API endpoint (an OkHttp interceptor, no network). */
class SessionRenewalTest {

    private class MapStorage : TokenStorage {
        val values = HashMap<String, Any?>()
        override fun getString(key: String) = values[key] as String?
        override fun getInt(key: String, default: Int) = values[key] as Int? ?: default
        override fun getLong(key: String, default: Long) = values[key] as Long? ?: default
        override fun putString(key: String, value: String?) {
            values[key] = value
        }
        override fun putInt(key: String, value: Int) {
            values[key] = value
        }
        override fun putLong(key: String, value: Long) {
            values[key] = value
        }
        override fun clear() = values.clear()
    }

    /** Fake kino.watch: refresh endpoint + a protected `/ping` that accepts one access token. */
    private class FakeServer {
        @Volatile var refreshStatus = 200
        @Volatile var refreshBody = """{"access_token":"access-2","refresh_token":"refresh-2","expires_in":3600}"""
        @Volatile var refreshFails = false
        @Volatile var refreshDelayMs = 0L
        @Volatile var acceptedAccess = "access-2"
        val refreshCalls = AtomicInteger()
        val refreshTokensSeen = ArrayList<String?>()
        val pingAuth = ArrayList<String?>()

        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            when (request.url.encodedPath) {
                "/api/oauth2/device" -> {
                    refreshCalls.incrementAndGet()
                    synchronized(refreshTokensSeen) { refreshTokensSeen += request.url.queryParameter("refresh_token") }
                    if (refreshDelayMs > 0) Thread.sleep(refreshDelayMs)
                    if (refreshFails) throw IOException("fake network down")
                    reply(request, refreshStatus, refreshBody)
                }
                else -> {
                    val auth = request.header("Authorization")
                    synchronized(pingAuth) { pingAuth += auth }
                    if (auth == "Bearer $acceptedAccess") reply(request, 200, "{}") else reply(request, 401, "{}")
                }
            }
        }).build()

        private fun reply(request: Request, code: Int, body: String) = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("fake")
            .header("Content-Type", "application/json")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private class Env(now: Long = 1_000_000L) {
        val server = FakeServer()
        val storage = MapStorage()
        var now = now
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        private fun plainClient() = HttpClient(OkHttp) {
            engine { preconfigured = server.client }
            install(ContentNegotiation) { json(json) }
        }

        val auth = AuthRepository(storage, OauthRepository(plainClient(), "http://fake.test"), clock = { this.now })
        val activations = AtomicInteger()
        val guard = SessionGuard(auth) { activations.incrementAndGet() }
        @Volatile var sentToken: String? = null

        val api: HttpClient = HttpClient(OkHttp) {
            engine { preconfigured = server.client }
            defaultRequest { sentToken?.let { header(HttpHeaders.Authorization, "Bearer $it") } }
        }.also { client ->
            client.installSessionRenewal(handler = { guard }, onToken = { sentToken = it })
        }

        fun storeSession(access: String = "access-1", refresh: String = "refresh-1", expiryOffsetMs: Long = -1_000L) {
            storage.putString("access_token", access)
            storage.putString("refresh_token", refresh)
            storage.putLong("token_expiry_ms", now + expiryOffsetMs)
            sentToken = access
        }

        fun ping(): HttpResponse = runBlocking { api.get("http://fake.test/ping") }
    }

    @Test
    fun expiredAccessWithRefreshRotatesAndSavesTokens() = runBlocking {
        val env = Env()
        env.storeSession()
        assertEquals(SessionState.Valid, env.auth.ensureSession())
        assertEquals("access-2", env.storage.getString("access_token"))
        assertEquals("refresh-2", env.storage.getString("refresh_token"))
        assertEquals(env.now + 3600 * 1000L - 60_000L, env.storage.getLong("token_expiry_ms", 0))
        assertEquals(1, env.server.refreshCalls.get())
        assertEquals(listOf<String?>("refresh-1"), env.server.refreshTokensSeen)
    }

    @Test
    fun validAccessMakesNoRefreshCall() = runBlocking {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        assertEquals(SessionState.Valid, env.auth.ensureSession())
        assertEquals(0, env.server.refreshCalls.get())
        assertEquals("access-1", env.storage.getString("access_token"))
    }

    @Test
    fun noRefreshTokenNeedsActivation() = runBlocking {
        val env = Env()
        assertEquals(SessionState.NeedsActivation, env.auth.ensureSession())
        assertEquals(0, env.server.refreshCalls.get())
    }

    @Test
    fun serverRejectionClearsTokens() = runBlocking {
        val rejections = listOf(
            401 to "{}",
            400 to """{"error":"invalid_grant"}""",
            200 to """{"error":"invalid_grant"}""",
        )
        for ((status, body) in rejections) {
            val env = Env()
            env.storeSession()
            env.server.refreshStatus = status
            env.server.refreshBody = body
            assertEquals("status $status", SessionState.NeedsActivation, env.auth.ensureSession())
            assertTrue("status $status", env.storage.values.isEmpty())
        }
    }

    @Test
    fun networkErrorAndServerErrorKeepTokensOffline() = runBlocking {
        val env = Env()
        env.storeSession()
        env.server.refreshFails = true
        assertEquals(SessionState.Offline, env.auth.ensureSession())
        env.server.refreshFails = false
        env.server.refreshStatus = 503
        assertEquals(SessionState.Offline, env.auth.ensureSession())
        assertEquals("access-1", env.storage.getString("access_token"))
        assertEquals("refresh-1", env.storage.getString("refresh_token"))
    }

    @Test
    fun refreshDoneLessThan4sAgoIsReused() = runBlocking {
        val env = Env()
        env.storeSession()
        assertEquals(SessionState.Valid, env.auth.ensureSession())
        env.now += 3_000L
        assertEquals(SessionState.Valid, env.auth.ensureSession(rejectedAccess = "access-2"))
        assertEquals(1, env.server.refreshCalls.get())
        env.now += 2_000L
        assertEquals(SessionState.Valid, env.auth.ensureSession(rejectedAccess = "access-2"))
        assertEquals(2, env.server.refreshCalls.get())
    }

    @Test
    fun apiUnauthorizedRefreshesOnceAndRepeatsOnce() {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        val response = env.ping()
        assertTrue(response.status.isSuccess())
        assertEquals(1, env.server.refreshCalls.get())
        assertEquals(listOf<String?>("Bearer access-1", "Bearer access-2"), env.server.pingAuth)
        assertEquals("refresh-2", env.storage.getString("refresh_token"))
        assertEquals(0, env.activations.get())
    }

    @Test
    fun twoParallelUnauthorizedRequestsShareOneRefresh() = runBlocking {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        env.server.refreshDelayMs = 200L
        val statuses = listOf(
            async(kotlinx.coroutines.Dispatchers.Default) { env.api.get("http://fake.test/a").status.value },
            async(kotlinx.coroutines.Dispatchers.Default) { env.api.get("http://fake.test/b").status.value },
        ).awaitAll()
        assertEquals(listOf(200, 200), statuses)
        assertEquals(1, env.server.refreshCalls.get())
    }

    @Test
    fun secondUnauthorizedClearsTokensAndOpensActivationOnce() {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        env.server.acceptedAccess = "never"
        assertEquals(401, env.ping().status.value)
        assertTrue(env.storage.values.isEmpty())
        assertEquals(1, env.server.refreshCalls.get())
        assertEquals(1, env.activations.get())
        // A later rejection of the same login does not open a second activation.
        assertEquals(401, env.ping().status.value)
        assertEquals(1, env.activations.get())
    }

    @Test
    fun refreshRejectedOpensActivation() {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        env.server.refreshStatus = 401
        assertEquals(401, env.ping().status.value)
        assertTrue(env.storage.values.isEmpty())
        assertEquals(1, env.activations.get())
    }

    @Test
    fun offlineRefreshKeepsTokensAndDoesNotRepeat() {
        val env = Env()
        env.storeSession(expiryOffsetMs = 600_000L)
        env.server.refreshFails = true
        assertEquals(401, env.ping().status.value)
        assertEquals(1, env.server.pingAuth.size)
        assertEquals("refresh-1", env.storage.getString("refresh_token"))
        assertEquals(0, env.activations.get())
    }
}
