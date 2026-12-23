package pub.tushflix.auth

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import pub.tushflix.api.DeviceCode
import pub.tushflix.api.OauthRepository
import pub.tushflix.data.TokenStorage
import java.io.IOException

/** Device-code request and polling against a fake OAuth endpoint; the clock moves only in the pause between polls. */
class ActivationPollTest {

    private object NoStorage : TokenStorage {
        override fun getString(key: String): String? = null
        override fun getInt(key: String, default: Int) = default
        override fun getLong(key: String, default: Long) = default
        override fun putString(key: String, value: String?) = Unit
        override fun putInt(key: String, value: Int) = Unit
        override fun putLong(key: String, value: Long) = Unit
        override fun clear() = Unit
    }

    private class Env {
        var now = 1_000_000L
        private val start = now
        val elapsed get() = now - start

        var polls = 0
        var pauses = 0

        /** Polls with these numbers (from 1) fail on the transport. */
        var failedPolls = emptySet<Int>()

        /** The poll with this number answers with a token. */
        var tokenOnPoll = 0

        var onPoll: () -> Unit = {}

        /** Status and body of the answer to the request for a code. */
        var codeAnswer = 200 to "{}"

        private val server = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            if (chain.request().url.queryParameter("grant_type") == "device_code") {
                val (status, body) = codeAnswer
                return@Interceptor reply(chain.request(), status, body)
            }
            val poll = ++polls
            onPoll()
            if (poll in failedPolls) throw IOException("fake network down")
            val body = if (poll == tokenOnPoll) {
                """{"access_token":"access-1","refresh_token":"refresh-1","expires_in":3600}"""
            } else {
                """{"error":"authorization_pending"}"""
            }
            reply(chain.request(), if (poll == tokenOnPoll) 200 else 400, body)
        }).build()

        private fun reply(request: Request, status: Int, body: String) = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("fake")
            .header("Content-Type", "application/json")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

        private val client = HttpClient(OkHttp) {
            engine { preconfigured = server }
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; isLenient = true }) }
        }

        val auth = AuthRepository(
            NoStorage,
            OauthRepository(client, "http://fake.test"),
            clock = { now },
            pause = { pauses++; now += it },
        )

        fun poll(expiresIn: Int, interval: Int = 5) = runBlocking {
            auth.pollForToken(DeviceCode(code = "c", expires_in = expiresIn, interval = interval), username = "")
        }
    }

    @Test
    fun refusedOrEmptyCodeAnswerThrows() = runBlocking {
        val env = Env()
        for (answer in listOf(400 to """{"error":"x"}""", 200 to "{}")) {
            env.codeAnswer = answer
            try {
                env.auth.getDeviceCode()
                fail("no code expected for $answer")
            } catch (e: IOException) {
                // expected
            }
        }
    }

    @Test
    fun fullCodeAnswerIsReturned() = runBlocking {
        val env = Env()
        env.codeAnswer = 200 to
            """{"code":"c","user_code":"AB12","verification_uri":"http://fake.test/d","interval":7,"expires_in":300}"""
        assertEquals(
            DeviceCode("c", "AB12", "http://fake.test/d", interval = 7, expires_in = 300),
            env.auth.getDeviceCode(),
        )
    }

    @Test
    fun pollEndsWithNullWhenTheCodeEnds() {
        val env = Env()
        assertNull(env.poll(expiresIn = 300))
        assertEquals(300_000L, env.elapsed)
        assertEquals(38, env.polls)
    }

    @Test
    fun pollErrorDoesNotEndThePoll() {
        val env = Env()
        env.failedPolls = setOf(1, 2)
        env.tokenOnPoll = 3
        assertEquals("access-1", env.poll(expiresIn = 300)?.access_token)
        assertEquals(16_000L, env.elapsed)
    }

    @Test
    fun codeWithoutLifetimeIsPolledFor30sWithAStepBetweenPolls() {
        val env = Env()
        assertNull(env.poll(expiresIn = 0, interval = 0))
        assertEquals(30_000L, env.elapsed)
        assertEquals(10, env.polls)
    }

    @Test
    fun tokenInTheLastPollIsReturned() {
        val env = Env()
        env.tokenOnPoll = 4
        assertEquals("access-1", env.poll(expiresIn = 30)?.access_token)
        assertEquals(24_000L, env.elapsed)
    }

    @Test
    fun cancellationIsThrownAndNotCountedAsAPollError() = runBlocking {
        val env = Env()
        lateinit var poll: Job
        env.onPoll = { poll.cancel() }
        val result = async(start = CoroutineStart.LAZY) {
            env.auth.pollForToken(DeviceCode(code = "c", expires_in = 300), username = "")
        }
        poll = result
        try {
            result.await()
            fail("cancellation expected")
        } catch (e: CancellationException) {
            assertTrue(result.isCancelled)
        }
        assertEquals(1, env.polls)
        assertEquals(0, env.pauses)
    }
}
