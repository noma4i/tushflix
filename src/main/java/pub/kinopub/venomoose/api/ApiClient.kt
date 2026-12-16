package pub.kinopub.venomoose.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.ktor.client.*
import io.ktor.client.engine.android.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.json.Json
import io.ktor.serialization.kotlinx.json.json

/**
 * Central HTTP client factory. Three Ktor clients share one base URL:
 *  - main:  Bearer token, api/v1
 *  - oauth: no token, api/oauth2
 *  - api2:  no token, api2/v1.1
 *
 * Base URL: http://cdn-service.online (old app c6/a.java:778, reversed Base64).
 * Timeouts from the old app (120/60, 30/30, 20/15 s) are a TODO: the Ktor 3
 * engine timeout API is unverified; defaults apply until a device run proves
 * the right call. No request logging: the old app logged tokens in plain
 * text (API.md defect 7) - the rewrite does not replicate that.
 */
class ApiClient private constructor(private val context: Context) {

    @Volatile
    private var authToken: String? = null

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun newClient(withAuth: Boolean): HttpClient = HttpClient(Android) {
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

    private val mainClient = newClient(withAuth = true)
    private val oauthClient = newClient(withAuth = false)
    private val api2Client = newClient(withAuth = false)

    private val oauthRepository: OauthRepository by lazy { OauthRepository(oauthClient) }
    private val mainRepository: MainRepository by lazy { MainRepository(mainClient) }
    private val extraRepository: ExtraRepository by lazy { ExtraRepository(api2Client) }

    val auth: OauthRepository get() = oauthRepository
    val catalog: MainRepository get() = mainRepository
    val extra: ExtraRepository get() = extraRepository

    /** Add or remove the Bearer token used by main API requests. */
    fun setAuthToken(token: String?) {
        authToken = token
    }

    /** Check network connectivity. */
    fun isOnline(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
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
        const val BASE_URL = "http://cdn-service.online"

        @Volatile
        private var instance: ApiClient? = null

        fun create(context: Context): ApiClient {
            return instance ?: synchronized(this) {
                instance ?: ApiClient(context.applicationContext).also { instance = it }
            }
        }
    }
}