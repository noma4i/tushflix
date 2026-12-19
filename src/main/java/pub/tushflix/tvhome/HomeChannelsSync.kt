package pub.tushflix.tvhome

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.TokenStore
import pub.tushflix.data.Ttl
import pub.tushflix.data.homeFeeds
import pub.tushflix.data.syncHomeFeed

/**
 * Triggers of the home screen sync. The channels read the local store only; the lists in it are
 * refreshed here by the owners in [Prefetch], then [HomeChannels.sync] publishes them.
 */
object HomeChannelsSync {
    private const val TAG = "HomeChannelsSync"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var lastRunAt: Long? = null

    /** Publishes the stored lists now. A failure is logged, never thrown. */
    suspend fun publish(app: TushflixApp, requestBrowsable: Boolean = false) {
        synchronized(lock) { lastRunAt = System.currentTimeMillis() }
        try {
            HomeChannels(app, app.localCatalog, TokenStore(app)).sync(requestBrowsable)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "home channels sync failed", e)
        }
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

    /** Periodic run: refresh the three source lists by ttl, then publish. */
    suspend fun refreshAndPublish(app: TushflixApp) {
        DblayerStore.ready.await()
        Prefetch.syncHistoryFirstPage(app, Ttl.HISTORY)
        Prefetch.syncWatching(app, "serials", Ttl.WATCHING)
        homeFeeds { app.apiClient.catalog }.firstOrNull { it.key == HomeChannels.FRESH_KEY }
            ?.let { app.localCatalog.syncHomeFeed(it) }
        publish(app)
    }
}
