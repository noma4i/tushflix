package pub.tushflix.tvhome

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.data.homeFeeds
import pub.tushflix.data.syncHomeFeed
import pub.tushflix.ui.NEW_EPISODE_TABS
import pub.tushflix.ui.syncStoredItem

/**
 * Triggers of the home screen sync. The rows read the local store only; the lists in it are
 * refreshed here by the owners in [Prefetch], then [HomeChannels.sync] publishes them.
 */
object HomeChannelsSync {
    private const val PARALLEL_DETAILS = 2
    private const val SWITCHES_REST_MS = 2_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var lastRunAt: Long? = null

    /** A player screen is visible: no detail fetches then. */
    @Volatile
    var videoOnScreen = false

    fun channels(app: TushflixApp) = HomeChannels(
        context = app,
        localCatalog = app.localCatalog,
        hidden = { app.hiddenContent.shown.value },
        signedIn = { app.authRepository.getRefreshToken() != null },
    )

    /**
     * Publishes again after a change of the hidden content switches (L7.9), once they rested
     * [SWITCHES_REST_MS]; the stored lists only, no request. Once per process.
     */
    @OptIn(FlowPreview::class)
    fun followSwitches(app: TushflixApp) {
        val switches = app.hiddenContent.shown
        scope.launch {
            // The first value is the state at the start, which the start sync publishes.
            switches.drop(1).debounce(SWITCHES_REST_MS).collect {
                if (app.authRepository.getRefreshToken() != null) publish(app)
            }
        }
    }

    /** Publishes the stored lists now. A failure is logged, never thrown. */
    suspend fun publish(app: TushflixApp) {
        synchronized(lock) { lastRunAt = System.currentTimeMillis() }
        HomeChannels.guardProvider("home sync") { channels(app).sync() }
    }

    /**
     * After watching: the history page is always fetched (the progress just changed), watching by its ttl,
     * then publish. A failed fetch keeps the stored rows. Skipped when a sync ran < 30 s ago.
     */
    fun afterWatching(app: TushflixApp) {
        val now = System.currentTimeMillis()
        val allowed = synchronized(lock) {
            shouldSyncNow(lastRunAt, now).also { if (it) lastRunAt = now }
        }
        if (!allowed) return
        scope.launch {
            DblayerStore.ready.await()
            Prefetch.syncHistoryFirstPage(app, 0)
            Prefetch.syncWatching(app, "serials", Ttl.WATCHING)
            publish(app)
        }
    }

    /** The user left the app: a one-time job fetches the missing or old trailer details, spec 09 P4.3. */
    fun afterLeaving(app: TushflixApp) {
        scope.launch {
            DblayerStore.ready.await()
            HomeChannels.guardProvider("home leave") {
                val state = HomeState(app)
                val now = System.currentTimeMillis()
                val needed = detailsJobNeeded(
                    signedIn = app.authRepository.getRefreshToken() != null,
                    fetchedAt = channels(app).trailerDetailTimes(),
                    lastStartAt = state.detailsJobStartedAt,
                    now = now,
                    maxAgeMs = Ttl.TRAILER,
                )
                if (needed) {
                    HomeChannelsWorker.runOnce(app)
                    state.detailsJobStartedAt = now
                }
            }
        }
    }

    fun afterSignOut(app: TushflixApp) {
        scope.launch { HomeChannels.guardProvider("home sign-out") { channels(app).clearPrograms() } }
    }

    /** Refreshes the source lists by ttl, then publishes. */
    suspend fun refreshAndPublish(app: TushflixApp) {
        DblayerStore.ready.await()
        Prefetch.syncHistoryFirstPage(app, Ttl.HISTORY)
        Prefetch.syncWatching(app, "serials", Ttl.WATCHING)
        val keys = HomeChannel.entries.flatMap(::channelSources).toSet()
        homeFeeds { app.apiClient.catalog }.filter { it.key in keys }.forEach { app.localCatalog.syncHomeFeed(it) }
        Prefetch.syncCatalog(app, POPULAR_SERIALS, Ttl.CATALOG)
        Prefetch.syncCatalog(app, NEW_EPISODE_TABS.first().second, Ttl.CATALOG)
        publish(app)
    }

    /** The background jobs only: fetches the item details for trailers and episode titles, then publishes. */
    suspend fun refreshDetails(app: TushflixApp) {
        val ids = HomeChannels.guardProvider("detail ids") { channels(app).detailIds() }.orEmpty()
        for (batch in ids.chunked(PARALLEL_DETAILS)) {
            // Before the player check: a player can open during the wait.
            app.apiClient.rateLimit.awaitQuiet()
            if (videoOnScreen) break
            coroutineScope {
                batch.map { async { syncStoredItem(app.localCatalog, app.apiClient, it, Ttl.TRAILER) } }.awaitAll()
            }
        }
        publish(app)
    }
}
