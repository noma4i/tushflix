package pub.tushflix.api

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.serialization.Serializable
import pub.tushflix.BuildConfig
import java.io.IOException

/**
 * OAuth 2 device flow. Source: OathInterface.java (decompiled).
 * All 3 calls: POST, parameters in the query string, empty body.
 * Client secret lives in secrets.properties (gitignored) and reaches
 * code via BuildConfig.OAUTH_CLIENT_SECRET. Never hardcode it here.
 */
class OauthRepository(
    clientProvider: () -> HttpClient,
    private val baseUrl: String = ApiClient.BASE_URL,
) {
    constructor(client: HttpClient, baseUrl: String = ApiClient.BASE_URL) : this({ client }, baseUrl)

    private val client by lazy(clientProvider)

    companion object {
        const val CLIENT_ID = "android"
    }

    /**
     * POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=<secret>
     * Returns a DeviceCode for the activation screen.
     * A status other than 2xx or an answer without code or user_code throws.
     */
    suspend fun getDeviceCode(): DeviceCode {
        val response = client.post("$baseUrl/api/oauth2/device") {
            parameter("grant_type", "device_code")
            parameter("client_id", CLIENT_ID)
            parameter("client_secret", BuildConfig.OAUTH_CLIENT_SECRET)
        }
        val status = response.status.value
        if (status !in 200..299) throw IOException("device code request failed: HTTP $status")
        val deviceCode = response.body<DeviceCode>()
        if (deviceCode.code.isBlank() || deviceCode.user_code.isBlank()) {
            throw IOException("device code answer has no code")
        }
        return deviceCode
    }

    /**
     * POST api/oauth2/device?grant_type=device_token&...
     * Polling: every (interval + 3) seconds until expires_in elapses.
     */
    suspend fun getDeviceToken(
        code: String,
        username: String,
        timestamp: Long
    ): Token {
        return client.post("$baseUrl/api/oauth2/device") {
            parameter("grant_type", "device_token")
            parameter("client_id", CLIENT_ID)
            parameter("client_secret", BuildConfig.OAUTH_CLIENT_SECRET)
            parameter("code", code)
            parameter("username", username)
            parameter("timestamp", timestamp.toString())
        }.body()
    }

    /**
     * POST api/oauth2/device?grant_type=refresh_token&...
     * One request, no state: single flight and token storage belong to AuthRepository.
     * HTTP 400/401 or an `error` body = [RefreshResult.Rejected]. Any other failure
     * (transport error, 5xx, other status, body without tokens) throws.
     */
    suspend fun refreshToken(refreshToken: String): RefreshResult {
        val response = client.post("$baseUrl/api/oauth2/device") {
            parameter("grant_type", "refresh_token")
            parameter("client_id", CLIENT_ID)
            parameter("client_secret", BuildConfig.OAUTH_CLIENT_SECRET)
            parameter("refresh_token", refreshToken)
        }
        val status = response.status.value
        if (status == 400 || status == 401) return RefreshResult.Rejected
        if (status !in 200..299) throw IOException("refresh failed: HTTP $status")
        val token = response.body<Token>()
        if (token.error != null) return RefreshResult.Rejected
        if (token.access_token.isNullOrEmpty()) throw IOException("refresh answer has no access token")
        return RefreshResult.Refreshed(token)
    }
}

/** Server answer to a refresh request. */
sealed interface RefreshResult {
    data class Refreshed(val token: Token) : RefreshResult
    data object Rejected : RefreshResult
}

@Serializable
data class DeviceCode(
    val code: String = "",
    val user_code: String = "",
    val verification_uri: String = "",
    val interval: Int = 5,
    val expires_in: Int = 600
)

@Serializable
data class Token(
    val access_token: String? = null,
    val refresh_token: String? = null,
    val expires_in: Int? = null,
    val error: String? = null,
)