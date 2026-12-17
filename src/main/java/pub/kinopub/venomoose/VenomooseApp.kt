package pub.kinopub.venomoose

import android.app.Application
import coil.Coil
import coil.ImageLoader
import okhttp3.OkHttpClient
import pub.kinopub.venomoose.api.ApiClient
import pub.kinopub.venomoose.auth.AuthRepository
import pub.kinopub.venomoose.data.TokenStore
import pub.kinopub.venomoose.media.Images
import pub.kinopub.venomoose.media.MediaLayerInterceptor
import pub.kinopub.venomoose.media.MediaLayerSetup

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
        // MediaLayer core first: images and cache budget depend on it.
        MediaLayerSetup.open(this)
        Images.init(this)
        apiClient = ApiClient.create(this)
        authRepository = AuthRepository(TokenStore(this), apiClient.auth)
        val token = authRepository.getAccessToken()
        if (token != null && authRepository.isTokenValid()) {
            apiClient.setAuthToken(token)
        }
    }
}