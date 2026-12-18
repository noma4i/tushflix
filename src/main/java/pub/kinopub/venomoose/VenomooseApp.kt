package pub.kinopub.venomoose

import android.app.Application
import coil.Coil
import coil.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import pub.kinopub.venomoose.api.ApiClient
import pub.kinopub.venomoose.auth.AuthRepository
import pub.kinopub.venomoose.data.DblayerStore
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

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // MediaLayer core first: images and cache budget depend on it.
        MediaLayerSetup.open(this)
        Images.init(this)
        // Local SQLite store opens in background; screens wait on its ready.
        appScope.launch { DblayerStore.open(this@VenomooseApp) }
        apiClient = ApiClient.create(this)
        authRepository = AuthRepository(TokenStore(this), apiClient.auth)
        val token = authRepository.getAccessToken()
        if (token != null && authRepository.isTokenValid()) {
            apiClient.setAuthToken(token)
        }
    }
}