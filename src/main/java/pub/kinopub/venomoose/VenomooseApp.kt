package pub.kinopub.venomoose

import android.app.Application
import pub.kinopub.venomoose.api.ApiClient
import pub.kinopub.venomoose.auth.AuthRepository
import pub.kinopub.venomoose.data.TokenStore

/**
 * Application singleton. Initializes the API client and the auth repository,
 * and restores a saved session when the stored token is still valid.
 */
class VenomooseApp : Application() {

    lateinit var apiClient: ApiClient
        private set

    lateinit var authRepository: AuthRepository
        private set

    override fun onCreate() {
        super.onCreate()
        apiClient = ApiClient.create(this)
        authRepository = AuthRepository(TokenStore(this), apiClient.auth)
        val token = authRepository.getAccessToken()
        if (token != null && authRepository.isTokenValid()) {
            apiClient.setAuthToken(token)
        }
    }
}