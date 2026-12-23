package pub.tushflix

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import pub.tushflix.media.PlaylistWarmer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.Coil
import coil.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.media.CacheKeeper
import okhttp3.OkHttpClient
import pub.tushflix.api.ApiClient
import pub.tushflix.auth.AuthRepository
import pub.tushflix.auth.SessionGuard
import pub.tushflix.ui.ActivateActivity
import java.util.concurrent.atomic.AtomicBoolean
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.HiddenContentStore
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Prefetch
import pub.tushflix.data.TokenStore
import pub.tushflix.data.shouldPrefetchOnStart
import pub.tushflix.media.Images
import pub.tushflix.media.MediaLayerSetup
import pub.tushflix.media.resetStreamCacheAtStart
import pub.tushflix.net.Network
import pub.tushflix.remote.RemoteLink
import pub.tushflix.remote.startRemote
import pub.tushflix.tvhome.HomeChannelsSync
import pub.tushflix.tvhome.HomeChannelsWorker
import pub.tushflix.update.Updates

/**
 * Application singleton. Initializes the API client and the auth repository,
 * and starts the session when the stored token is still valid (otherwise LaunchActivity
 * renews it first).
 */
class TushflixApp : Application() {

    lateinit var apiClient: ApiClient
        private set

    lateinit var authRepository: AuthRepository
        private set

    val localCatalog: LocalCatalog by lazy { LocalCatalog(ApiClient.json, hidden = hiddenContent.shown) }

    /** The switches of the hidden content, spec 08-local-first L7. */
    val hiddenContent: HiddenContentStore by lazy { HiddenContentStore(this) }

    /** The phone remote, spec 12. */
    lateinit var remote: RemoteLink
        private set

    /** In-app update from GitHub releases, spec 13. */
    val updates: Updates by lazy { Updates(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionStarted = AtomicBoolean(false)

    /** Spec M1.1b. It outlives the screens: opening the player keeps a running warm-up. */
    internal val playlistWarmer by lazy {
        PlaylistWarmer(
            scope = CoroutineScope(appScope.coroutineContext + Dispatchers.Main.immediate),
            clock = SystemClock::elapsedRealtime,
            log = { Log.d("PlaylistWarmer", it) },
        )
    }

    /** The cache reset of this start (M3.11, M3.9); the prefetch waits for its end. */
    lateinit var startReset: Job
        private set

    /** Spec M3.10: the one owner of the disk cache limits. */
    internal val cacheKeeper by lazy {
        CacheKeeper(
            scope = CoroutineScope(appScope.coroutineContext + Dispatchers.IO),
            read = { withContext(Dispatchers.IO) { MediaLayerSetup.currentSpace(this@TushflixApp) } },
            give = MediaLayerSetup::applyLimits,
            dropUpdateFile = { withContext(Dispatchers.Main.immediate) { updates.dropFile() } },
            onFailure = { Log.w("CacheKeeper", "cache limits not applied", it) },
        )
    }

    override fun onCreate() {
        super.onCreate()
        Network.init(this)
        apiClient = ApiClient.create(this)
        warmNetwork()
        // MediaLayer core first: images and cache budget depend on it.
        MediaLayerSetup.open(this)
        Images.init(this)
        appScope.launch(Dispatchers.IO) { MediaLayerSetup.deleteStaleImageCache(this@TushflixApp) }
        // Local SQLite store opens in background; screens wait on its ready.
        startReset = appScope.launch {
            DblayerStore.open(this@TushflixApp)
            resetStreamCacheAtStart(this@TushflixApp)
        }
        authRepository = AuthRepository(TokenStore(this), apiClient.auth)
        apiClient.setSessionHandler(SessionGuard(authRepository, ::openActivation))
        if (authRepository.isTokenValid()) startSession()
        HomeChannelsSync.followSwitches(this)
        remote = startRemote(this)
        watchForeground()
        updates.open()
        cacheKeeper.trigger()
    }

    /**
     * Spec M4.1: the HTTP clients are built off the main thread. A failure is not kept, so the first
     * use builds again and reports it.
     */
    private fun warmNetwork() {
        appScope.launch {
            runCatching {
                Network.client
                apiClient.warmUp()
            }.onFailure { Log.w("TushflixApp", "network warm-up failed: ${it.javaClass.simpleName}") }
        }
    }

    /** Registered for every process: the first sign-in does not pass [startSession]. */
    private fun watchForeground() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                cacheKeeper.foreground()
            }

            override fun onStop(owner: LifecycleOwner) {
                cacheKeeper.background()
                HomeChannelsSync.afterLeaving(this@TushflixApp)
            }
        })
    }

    /**
     * Session start work, once per process: Bearer token, home channels, prefetch, background-return
     * watch. Called from [onCreate] when the access token is valid and from LaunchActivity after
     * a refresh at launch. Main thread only.
     */
    fun startSession() {
        if (!sessionStarted.compareAndSet(false, true)) return
        apiClient.setAuthToken(authRepository.getAccessToken())
        HomeChannelsWorker.schedule(this)
        appScope.launch {
            HomeChannelsSync.publish(this@TushflixApp)
        }
        Prefetch.start(this)
        watchBackgroundReturn()
    }

    /**
     * The session is dead (refresh rejected or a renewed token rejected). Opens the activation
     * screen as a new task, only while the app is visible: background work only fails.
     */
    private fun openActivation() {
        Handler(Looper.getMainLooper()).post {
            if (!ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@post
            startActivity(
                Intent(this, ActivateActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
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