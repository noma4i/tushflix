package pub.tushflix.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.util.concurrent.TimeUnit
import io.ktor.client.*
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import pub.tushflix.net.Network
import io.ktor.serialization.kotlinx.json.json

/**
 * Central HTTP client factory. Three Ktor clients share one base URL:
 *  - main:  Bearer token, api/v1; 401 -> session renewal -> one repeat
 *  - oauth: no token, api/oauth2
 *  - api2:  no token, api2/v1.1
 *
 * Requests are built on [BASE_URL] and go to the current address of [ApiAddresses] (spec M1.1h),
 * in rank order: https://cdn-service.online, http://cdn-service.online,
 * http://cdn-service.online. (dot at the end).
 * A 429 answer repeats after a wait ([RateLimitRetry], spec M1.1k).
 * Timeouts: Ktor defaults apply until a device run proves the right call.
 * No request logging: tokens must stay out of logs.
 * Every client is made at its first use, once (spec M4.1); the constructor builds no client.
 */
class ApiClient private constructor(private val context: Context) {

    @Volatile
    private var authToken: String? = null

    private val addresses by lazy {
        ApiAddresses(
            addresses = API_ADDRESSES,
            probeBase = Network.client,
            store = PrefsAddressStore(context),
            wallMs = System::currentTimeMillis,
            monotonicMs = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
            log = { Log.i(LOG_TAG, it) },
        )
    }

    /** The repeat after a 429, and what the background waits on; it needs no client. */
    internal val rateLimit = RateLimitRetry(::waitUnlessCanceled, { Log.i(RATE_LOG_TAG, it) })

    /** The one OkHttp client of API requests; it shares the pool and the dispatcher of [Network]. */
    val http: OkHttpClient by lazy {
        Network.client.newBuilder()
            .addInterceptor(rateLimit)
            .addInterceptor(addresses)
            .addNetworkInterceptor(addresses.reachedMarker)
            .build()
    }

    private fun newClient(withAuth: Boolean): HttpClient = HttpClient(OkHttp) {
        engine { preconfigured = http }
        install(ContentNegotiation) { json(json) }
        if (withAuth) {
            defaultRequest {
                val token = authToken
                if (token != null) {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
            }
        }
    }

    @Volatile
    private var sessionHandler: SessionHandler? = null

    private val mainClient by lazy {
        newClient(withAuth = true).also { client ->
            client.installSessionRenewal(handler = { sessionHandler }, onToken = { authToken = it })
        }
    }
    private val oauthClient by lazy { newClient(withAuth = false) }
    private val api2Client by lazy { newClient(withAuth = false) }

    /** Makes its client at the first request: the owner of the session is built on the main thread. */
    val auth: OauthRepository by lazy { OauthRepository({ oauthClient }) }
    val catalog: MainRepository by lazy { MainRepository(mainClient) }
    val extra: ExtraRepository by lazy { ExtraRepository(api2Client) }

    /** Makes every client now; a first use on another thread waits for the same object. */
    fun warmUp() {
        mainClient
        oauthClient
        api2Client
    }

    /** Add or remove the Bearer token used by main API requests. */
    fun setAuthToken(token: String?) {
        authToken = token
    }

    /** Owner of 401 answers of main API requests: one refresh, then the request repeats once. */
    fun setSessionHandler(handler: SessionHandler?) {
        sessionHandler = handler
    }

    /** Check network connectivity. */
    fun isOnline(ctx: Context): Boolean {
        val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    }

    fun close() {
        mainClient.close()
        oauthClient.close()
        api2Client.close()
    }

    companion object {
        const val BASE_URL = "https://cdn-service.online"

        private const val LOG_TAG = "ApiAddress"
        private const val RATE_LOG_TAG = "ApiRateLimit"

        /** The one Json instance of the app: REST bodies and stored payloads decode with it. */
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        @Volatile
        private var instance: ApiClient? = null

        fun create(context: Context): ApiClient {
            return instance ?: synchronized(this) {
                instance ?: ApiClient(context.applicationContext).also { instance = it }
            }
        }
    }
}