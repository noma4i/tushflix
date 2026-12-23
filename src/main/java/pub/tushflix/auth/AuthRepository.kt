package pub.tushflix.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import pub.tushflix.api.DeviceCode
import pub.tushflix.api.OauthRepository
import pub.tushflix.api.RefreshResult
import pub.tushflix.api.Token
import pub.tushflix.data.TokenStorage

/** Result of [AuthRepository.ensureSession]. */
enum class SessionState {
    /** The stored access token works. */
    Valid,

    /** No usable session: the user must activate the device again. */
    NeedsActivation,

    /** Refresh did not reach the server answer: the app opens with stored content, tokens stay. */
    Offline,
}

/**
 * OAuth2 device flow + token persistence + session renewal.
 *  - poll every (interval + 3) s while the device code lives (expires_in, at least 30 s)
 *  - token expiry stored as now + expires_in - 60 s
 *  - [ensureSession] is the one owner of renewal: one refresh at a time, rotated tokens saved,
 *    tokens cleared only when the server rejects the refresh token
 * Device notification (device/notify) lives in MainRepository; the
 * activation screen calls it after saving tokens.
 */
class AuthRepository(
    private val tokens: TokenStorage,
    private val oauthRepo: OauthRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {

    companion object {
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_EXPIRY = "token_expiry_ms"
        private const val KEY_DEVICE_ID = "device_id"

        private const val POLL_OFFSET_MS = 3_000L
        private const val MIN_CODE_LIFETIME_S = 30
        private const val EXPIRY_BUFFER_MS = 60_000L
        private const val REUSE_WINDOW_MS = 4_000L
        private const val REFRESH_TIMEOUT_MS = 15_000L
    }

    private val refreshLock = Mutex()
    private var lastRefreshAt: Long? = null

    /** Counts device-flow logins. A caller that opens the activation screen once per login compares it. */
    @Volatile
    var loginEpoch = 0
        private set

    suspend fun getDeviceCode(): DeviceCode = oauthRepo.getDeviceCode()

    /**
     * Poll until the user activates on the website or the code ends: its `expires_in`, at least 30 s.
     * Returns null when the code ended without a login. Server errors keep the loop running;
     * cancellation is thrown.
     */
    suspend fun pollForToken(code: DeviceCode, username: String): Token? {
        val deadline = clock() + maxOf(code.expires_in, MIN_CODE_LIFETIME_S) * 1000L
        val step = code.interval * 1000L + POLL_OFFSET_MS
        while (clock() < deadline) {
            val response = try {
                oauthRepo.getDeviceToken(code.code, username, clock())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (response?.access_token != null && response.refresh_token != null) {
                return response
            }
            // The last pause ends with the code, so the next code is not late.
            pause(minOf(step, deadline - clock()))
        }
        return null
    }

    fun saveTokens(token: Token, deviceId: Int) {
        storeToken(token)
        tokens.putInt(KEY_DEVICE_ID, deviceId)
        loginEpoch++
    }

    private fun storeToken(token: Token) {
        val expiresIn = token.expires_in ?: 0
        val expiry = clock() + expiresIn * 1000L - EXPIRY_BUFFER_MS
        tokens.putString(KEY_ACCESS, token.access_token)
        // kino.watch rotates the refresh token on every refresh: the answer holds the new one.
        token.refresh_token?.let { tokens.putString(KEY_REFRESH, it) }
        tokens.putLong(KEY_EXPIRY, expiry)
    }

    /** True when the stored access token has not expired. No network. */
    fun isTokenValid(): Boolean {
        val access = tokens.getString(KEY_ACCESS) ?: return false
        return access.isNotEmpty() && clock() < tokens.getLong(KEY_EXPIRY, 0)
    }

    fun getAccessToken(): String? = tokens.getString(KEY_ACCESS)

    fun getRefreshToken(): String? = tokens.getString(KEY_REFRESH)

    fun getDeviceId(): Int = tokens.getInt(KEY_DEVICE_ID, 0)

    fun clearTokens() = tokens.clear()

    /**
     * Make the stored session usable. [rejectedAccess] = the access token a server call just
     * answered with 401; it forces a refresh unless another caller already replaced it.
     * One refresh runs at a time for the process, waiting callers get its result, and a refresh
     * finished less than 4 s ago is reused.
     */
    suspend fun ensureSession(rejectedAccess: String? = null): SessionState = refreshLock.withLock {
        val access = tokens.getString(KEY_ACCESS)
        val refresh = tokens.getString(KEY_REFRESH)
        if (refresh.isNullOrEmpty()) {
            tokens.clear()
            return SessionState.NeedsActivation
        }
        val hasAccess = !access.isNullOrEmpty()
        val refreshedAt = lastRefreshAt
        if (hasAccess && refreshedAt != null && clock() - refreshedAt < REUSE_WINDOW_MS) return SessionState.Valid
        val rejected = hasAccess && access == rejectedAccess
        if (hasAccess && !rejected && isTokenValid()) return SessionState.Valid
        refreshWith(refresh)
    }

    private suspend fun refreshWith(refresh: String): SessionState {
        val result = try {
            withTimeoutOrNull(REFRESH_TIMEOUT_MS) { oauthRepo.refreshToken(refresh) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return SessionState.Offline
        return when (result) {
            RefreshResult.Rejected -> {
                tokens.clear()
                SessionState.NeedsActivation
            }
            is RefreshResult.Refreshed -> {
                storeToken(result.token)
                lastRefreshAt = clock()
                SessionState.Valid
            }
        }
    }
}
