package pub.tushflix

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.Coil
import coil.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import pub.tushflix.api.ApiClient
import pub.tushflix.auth.AuthRepository
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Prefetch
import pub.tushflix.data.TokenStore
import pub.tushflix.data.shouldPrefetchOnStart
import pub.tushflix.media.Images
import pub.tushflix.media.MediaLayerInterceptor
import pub.tushflix.media.MediaLayerSetup
import pub.tushflix.tvhome.HomeChannels
import pub.tushflix.tvhome.HomeChannelsWorker

/**
 * Application singleton. Initializes the API client and the auth repository,
 * and restores a saved session when the stored token is still valid.
 */
class TushflixApp : Application() {

    lateinit var apiClient: ApiClient
        private set

    lateinit var authRepository: AuthRepository
        private set

    val localCatalog: LocalCatalog by lazy { LocalCatalog(ApiClient.json) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // MediaLayer core first: images and cache budget depend on it.
        MediaLayerSetup.open(this)
        Images.init(this)
        appScope.launch(Dispatchers.IO) { MediaLayerSetup.deleteStaleImageCache(this@TushflixApp) }
        // Local SQLite store opens in background; screens wait on its ready.
        appScope.launch { DblayerStore.open(this@TushflixApp) }
        apiClient = ApiClient.create(this)
        authRepository = AuthRepository(TokenStore(this), apiClient.auth)
        val token = authRepository.getAccessToken()
        if (token != null && authRepository.isTokenValid()) {
            apiClient.setAuthToken(token)
            HomeChannelsWorker.schedule(this)
            appScope.launch {
                HomeChannels(this@TushflixApp, apiClient.catalog, TokenStore(this@TushflixApp))
                    .sync(requestBrowsable = true)
            }
            Prefetch.start(this)
            watchBackgroundReturn()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_UI_HIDDEN) {
            Images.loader.memoryCache?.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        Images.loader.memoryCache?.clear()
    }

    /** A return to the foreground after 15 minutes or more in the background fetches the user lists again. */
    private fun watchBackgroundReturn() {
        var lastBackgroundAt: Long? = null
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                lastBackgroundAt = System.currentTimeMillis()
            }

            override fun onStart(owner: LifecycleOwner) {
                if (shouldPrefetchOnStart(lastBackgroundAt, System.currentTimeMillis()) &&
                    authRepository.isTokenValid()
                ) {
                    Prefetch.start(this@TushflixApp)
                }
            }
        })
    }
}