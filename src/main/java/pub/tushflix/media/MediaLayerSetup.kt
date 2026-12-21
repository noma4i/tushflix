package pub.tushflix.media

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.StatFs
import android.util.Log
import coil.Coil
import coil.ImageLoader
import coil.memory.MemoryCache
import com.noma4i.medialayer.CacheStrategy
import com.noma4i.medialayer.DeviceMemory
import com.noma4i.medialayer.Evict
import com.noma4i.medialayer.KeyRewrite
import com.noma4i.medialayer.Kind
import com.noma4i.medialayer.MediaItem
import com.noma4i.medialayer.TraceSink
import com.noma4i.medialayer.setTraceSink
import kotlinx.coroutines.Dispatchers
import pub.tushflix.BuildConfig
import com.noma4i.medialayer.Limits
import com.noma4i.medialayer.AudioFocus
import com.noma4i.medialayer.MediaLayer
import com.noma4i.medialayer.OpenConfig
import com.noma4i.medialayer.PoolSettings
import com.noma4i.medialayer.SettingsStore
import java.io.File

/**
 * MediaLayer owner settings: one shared disk cache budget (video + images limits from
 * [effectiveLimits], always above a free-space reserve), LRU eviction, images fetched
 * through the core, video streams routed through the core proxy. Opened once at start.
 */
object MediaLayerSetup {

    private const val TAG = "MediaLayerSetup"

    /**
     * kino.pub token is the path segment after /manifest/hls4/, /hls/ or /pd/; the cache key keeps
     * the path after it. The named group `token` lets MediaLayer cache playlists and serve them
     * with the token of the current request.
     */
    internal const val KINOPUB_TOKEN_PATTERN = "^https?://[^/]+/(manifest/hls4|hls|pd)/(?P<token>[^/]+)/"
    internal const val KINOPUB_TOKEN_REPLACEMENT = "kp/\$1/"

    @Volatile
    var media: MediaLayer? = null
        private set

    fun open(context: Context) {
        if (media != null) return
        try {
            val dir = File(context.cacheDir, "medialayer").apply { mkdirs() }
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mem = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mem)
            val device = DeviceMemory(
                totalMb = (mem.totalMem / (1024 * 1024)).toUInt(),
                heapClassMb = (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toUInt(),
                lowRam = mem.lowMemory,
            )
            val budgets = kindBudgets(currentLimits(context))
            val limits = Limits(
                budget = budgets.budget.toULong(),
                imageBudget = budgets.imageBudget.toULong(),
                videoBudget = budgets.videoBudget.toULong(),
                minBudget = budgets.minBudget.toULong(),
                shrinkTo = 0.9,
                memoryBudget = 256UL * 1024UL * 1024UL,
                slots = 3u,
                prefetchFrom = 1u,
                prefetchTo = 3u,
                leadingChunks = listOf(2u, 1u),
                prefetchBudgetMib = 64u,
                timeoutSeconds = 30u,
                maxConcurrent = 2u,
                maxPlaylistConcurrent = 8u,
                diskReserve = 500UL * 1024UL * 1024UL,
                playlistMaxAgeDays = 7u,
                dedupeWindowSeconds = 60u,
                dedupeMaxEntries = 500u,
                playbackChunksAhead = 2u,
                evict = Evict.Lru,
            )
            val config = OpenConfig(
                dir = dir.absolutePath,
                fetcher = HttpFetcher(),
                settings = PrefsSettingsStore(context),
                slots = null,
                device = device,
                defaults = limits,
                pool = PoolSettings(reach = 1u, holdOffMs = 1000UL, trimDelayMs = 30_000UL),
                audioFocus = AudioFocus.MIX,
                adaptiveBitrate = true,
                cacheKeyRewrites = listOf(KeyRewrite(KINOPUB_TOKEN_PATTERN, KINOPUB_TOKEN_REPLACEMENT)),
            )
            if (BuildConfig.DEBUG && Log.isLoggable("MediaLayerTrace", Log.VERBOSE)) {
                setTraceSink(object : TraceSink {
                    override fun line(text: String) {
                        Log.d("MediaLayerTrace", text)
                    }
                })
            }
            media = MediaLayer.open(config)
            Log.i(
                TAG,
                "opened: dir=${dir.absolutePath} budget=${budgets.budget / MB} MiB " +
                    "image=${budgets.imageBudget / MB} MiB video=${budgets.videoBudget / MB} MiB",
            )
        } catch (e: Exception) {
            // MediaLayer down: image requests fail, placeholders stay.
            Log.e(TAG, "open failed", e)
        }
    }

    /** Limits for the saved choice and the storage of `filesDir` right now. */
    fun currentLimits(context: Context): CacheLimits = currentSpace(context).limits

    /** The limits and the low space state of this moment, from one read of the storage. */
    internal fun currentSpace(context: Context): SpaceReading {
        val stat = StatFs(context.filesDir.absolutePath)
        val saved = CacheSettings(context)
        val free = policyFreeBytes(stat.availableBytes, ownCacheBytes(context))
        return SpaceReading(
            limits = effectiveLimits(saved.mode, saved.videoMb, saved.imagesMb, free, stat.totalBytes),
            low = usableBytes(free, stat.totalBytes) == 0L,
        )
    }

    /** Bytes of the own MediaLayer cache dir; a missing dir is 0. */
    fun ownCacheBytes(context: Context): Long =
        File(context.cacheDir, "medialayer").walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * Gives the core the budget of [limits]; other limit fields stay as they are. The only caller is
     * [CacheKeeper], which remembers what the core took.
     */
    internal suspend fun applyLimits(limits: CacheLimits) {
        val layer = checkNotNull(media) { "MediaLayer core is down" }
        val budgets = kindBudgets(limits)
        layer.setLimits(
            layer.limits().copy(
                budget = budgets.budget.toULong(),
                imageBudget = budgets.imageBudget.toULong(),
                videoBudget = budgets.videoBudget.toULong(),
                minBudget = budgets.minBudget.toULong(),
            ),
        )
    }

    /** Bytes on disk per kind. */
    suspend fun usage(): Map<Kind, Long> {
        val layer = checkNotNull(media) { "MediaLayer core is down" }
        return layer.stats().kinds.associate { it.kind to it.bytes.toLong() }
    }

    /** Clears one kind; null clears images and video. */
    suspend fun clear(kind: Kind?) {
        val layer = checkNotNull(media) { "MediaLayer core is down" }
        val kinds = if (kind == null) listOf(Kind.IMAGE, Kind.VIDEO) else listOf(kind)
        kinds.forEach { layer.clear(it) }
    }

    /** Removes the cache dir of the old Coil disk cache; MediaLayer owns image disk caching. */
    fun deleteStaleImageCache(context: Context) {
        File(context.cacheDir, "image_cache").deleteRecursively()
    }

    /**
     * Playable url for a video stream: the core proxy url that caches chunks on disk.
     * Throws when the core is down or the route fails: no direct-url fallback.
     */
    suspend fun streamUrl(url: String): String = routeUrl(media != null) {
        val layer = checkNotNull(media) { "MediaLayer core is down" }
        layer.readRoute(MediaItem(Kind.VIDEO, url, emptyMap(), null, null, false, CacheStrategy.WINDOW)).url
    }
}

/** Runs [route] when the core is up; a down core or a route error is a failure, never a direct url. */
internal suspend fun routeUrl(coreUp: Boolean, route: suspend () -> String): String {
    check(coreUp) { "MediaLayer core is down" }
    return route()
}

/** True when [url] points at the local MediaLayer proxy. */
internal fun isProxyUrl(url: String): Boolean =
    runCatching { java.net.URI(url).host == "127.0.0.1" }.getOrDefault(false)

/** Core settings live in SharedPreferences on disk. */
class PrefsSettingsStore(context: Context) : SettingsStore {

    private val prefs = context.getSharedPreferences("medialayer_settings", Context.MODE_PRIVATE)

    override fun read(key: String): String? = prefs.getString(key, null)

    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/**
 * Coil singleton: images decode through coil2, bytes come from the MediaLayer
 * core through [MediaLayerImageFetcher]; network and disk belong to the core.
 */
object Images {

    lateinit var loader: ImageLoader
        private set

    fun init(app: Application) {
        loader = ImageLoader(app).newBuilder()
            .memoryCache { MemoryCache.Builder(app).maxSizePercent(0.15).build() }
            .diskCache(null)
            .allowRgb565(true)
            // Two decodes at once, so decoding never takes every core from the UI (spec 07 W7.4).
            .decoderDispatcher(Dispatchers.IO.limitedParallelism(2))
            .components { add(MediaLayerImageFetcher.Factory()) }
            .build()
        Coil.setImageLoader(loader)
    }
}
