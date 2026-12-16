package pub.kinopub.venomoose.api

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlinx.serialization.Serializable
import pub.kinopub.venomoose.BuildConfig

/**
 * OAuth 2 device flow. Source: OathInterface.java (decompiled).
 * All 3 calls: POST, parameters in the query string, empty body.
 * Client secret lives in secrets.properties (gitignored) and reaches
 * code via BuildConfig.OAUTH_CLIENT_SECRET. Never hardcode it here.
 */
class OauthRepository(
    private val client: HttpClient
) {

    companion object {
        const val CLIENT_ID = "android"
    }

    /**
     * POST api/oauth2/device?grant_type=device_code&client_id=android&client_secret=<secret>
     * Returns a DeviceCode for the activation screen.
     */
    suspend fun getDeviceCode(): DeviceCode {
        return client.post("${ApiClient.BASE_URL}/api/oauth2/device") {
            parameter("grant_type", "device_code")
            parameter("client_id", CLIENT_ID)
            parameter("client_secret", BuildConfig.OAUTH_CLIENT_SECRET)
        }.body()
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
        return client.post("${ApiClient.BASE_URL}/api/oauth2/device") {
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
     * Triggered on 401. Max 1 refresh per 4 s. Parallel requests wait.
     * Failure clears both tokens.
     */
    suspend fun refreshToken(refreshToken: String): Token {
        return client.post("${ApiClient.BASE_URL}/api/oauth2/device") {
            parameter("grant_type", "refresh_token")
            parameter("client_id", CLIENT_ID)
            parameter("client_secret", BuildConfig.OAUTH_CLIENT_SECRET)
            parameter("refresh_token", refreshToken)
        }.body()
    }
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
    val expires_in: Int? = null
)