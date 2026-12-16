package pub.kinopub.venomoose.auth

import kotlinx.coroutines.delay
import pub.kinopub.venomoose.api.DeviceCode
import pub.kinopub.venomoose.api.OauthRepository
import pub.kinopub.venomoose.api.Token
import pub.kinopub.venomoose.data.TokenStore

/**
 * OAuth2 device flow + token persistence.
 * Old app behavior (API.md section 2):
 *  - poll every (interval + 3) s until expires_in; window 600 s
 *  - token expiry stored as now + expires_in - 60 s (n5/c.java:80)
 *  - refresh failure clears both tokens (x0/l.java)
 * Device notification (device/notify) lives in MainRepository; the
 * activation screen calls it after saving tokens.
 */
class AuthRepository(
    private val tokens: TokenStore,
    private val oauthRepo: OauthRepository,
) {

    companion object {
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_EXPIRY = "token_expiry_ms"
        private const val KEY_DEVICE_ID = "device_id"

        private const val POLL_OFFSET_MS = 3_000L
        private const val MAX_ACTIVATION_MS = 600_000L
        private const val EXPIRY_BUFFER_MS = 60_000L
    }

    suspend fun getDeviceCode(): DeviceCode = oauthRepo.getDeviceCode()

    /**
     * Poll until the user activates on the website or the window ends.
     * Server errors keep the loop running until the deadline (old app
     * ignored 429/504; the pending-state contract is undocumented,
     * API.md section 8 open items).
     */
    suspend fun pollForToken(deviceCode: String, username: String, interval: Int): Token {
        val deadline = System.currentTimeMillis() + MAX_ACTIVATION_MS
        while (System.currentTimeMillis() < deadline) {
            val response = try {
                oauthRepo.getDeviceToken(deviceCode, username, System.currentTimeMillis())
            } catch (_: Exception) {
                delay(interval * 1000L + POLL_OFFSET_MS)
                continue
            }
            if (response.access_token != null && response.refresh_token != null) {
                return response
            }
            delay(interval * 1000L + POLL_OFFSET_MS)
        }
        throw ActivationTimeoutException("Activation timed out after ${MAX_ACTIVATION_MS / 1000} s")
    }

    fun saveTokens(token: Token, deviceId: Int) {
        val expiresIn = token.expires_in ?: 0
        val expiry = System.currentTimeMillis() + expiresIn * 1000L - EXPIRY_BUFFER_MS
        tokens.putString(KEY_ACCESS, token.access_token)
        tokens.putString(KEY_REFRESH, token.refresh_token)
        tokens.putLong(KEY_EXPIRY, expiry)
        tokens.putInt(KEY_DEVICE_ID, deviceId)
    }

    fun isTokenValid(): Boolean {
        val access = tokens.getString(KEY_ACCESS) ?: return false
        return access.isNotEmpty() && System.currentTimeMillis() < tokens.getLong(KEY_EXPIRY, 0)
    }

    fun getAccessToken(): String? = tokens.getString(KEY_ACCESS)

    fun getRefreshToken(): String? = tokens.getString(KEY_REFRESH)

    fun getDeviceId(): Int = tokens.getInt(KEY_DEVICE_ID, 0)

    fun clearTokens() = tokens.clear()

    /** Refresh; on failure clear tokens (old app x0/l.java behavior). */
    suspend fun refreshToken(): Token? {
        val stored = getRefreshToken() ?: return null
        return try {
            oauthRepo.refreshToken(stored)
        } catch (e: Exception) {
            clearTokens()
            throw e
        }
    }
}

class ActivationTimeoutException(message: String) : RuntimeException(message)