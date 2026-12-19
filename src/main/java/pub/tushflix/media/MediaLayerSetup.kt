package pub.tushflix.media

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.StatFs
import android.util.Log
import coil.Coil
import coil.ImageLoader
import coil.memory.MemoryCache
import com.noma4i.medialayer.BodyReader
import com.noma4i.medialayer.CacheStrategy
import com.noma4i.medialayer.Kind
import com.noma4i.medialayer.MediaItem as CoreMediaItem
import kotlinx.coroutines.CancellationException
import com.noma4i.medialayer.DeviceMemory
import com.noma4i.medialayer.Evict
import com.noma4i.medialayer.Fetcher
import com.noma4i.medialayer.FetchRequest
import com.noma4i.medialayer.FetchResponse
import com.noma4i.medialayer.Limits
import com.noma4i.medialayer.AudioFocus
import com.noma4i.medialayer.MediaLayer
import com.noma4i.medialayer.OpenConfig
import com.noma4i.medialayer.PoolSettings
import com.noma4i.medialayer.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import pub.tushflix.net.Network
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.InputStream

/**
 * MediaLayer owner settings: one shared disk cache budget of 200 MB for
 * images and video, LRU eviction, images fetched through the core, video
 * streams routed through the core proxy. Opened once at start.
 */
object MediaLayerSetup {

    const val BUDGET_MB = 200L

    internal const val LOW_BUDGET_MB = 30L

    private const val TAG = "MediaLayerSetup"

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
            val budgetMb = cacheBudgetMb(context.filesDir.let { StatFs(it.absolutePath).availableBytes })
            val limits = Limits(
                budget = budgetMb.toULong() * 1024UL * 1024UL,
                minBudget = minOf(budgetMb, 64).toULong() * 1024UL * 1024UL,
                shrinkTo = 0.9,
                memoryBudget = 256UL * 1024UL * 1024UL,
                slots = 3u,
                prefetchFrom = 1u,
                prefetchTo = 3u,
                leadingChunks = listOf(2u, 1u),
                prefetchBudgetMib = 64u,
                timeoutSeconds = 30u,
                maxConcurrent = 2u,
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
            )
            media = MediaLayer.open(config)
            Log.i(TAG, "opened: dir=${dir.absolutePath} budget=$budgetMb MiB")
        } catch (e: Exception) {
            // MediaLayer down: images fall back to direct network.
            Log.e(TAG, "open failed", e)
        }
    }

    /** Removes the cache dir of the old Coil disk cache; MediaLayer owns image disk caching. */
    fun deleteStaleImageCache(context: Context) {
        File(context.cacheDir, "image_cache").deleteRecursively()
    }

    /**
     * Playable url for a video stream: the core proxy url that caches chunks on disk.
     * Returns the input url when the core is down or the route fails.
     */
    suspend fun streamUrl(url: String): String {
        val layer = media ?: return url
        return try {
            layer.readRoute(CoreMediaItem(Kind.VIDEO, url, emptyMap(), null, null, false, CacheStrategy.WINDOW)).url
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "readRoute failed, direct url", e)
            url
        }
    }

    /** Bytes from the MediaLayer cache core; null when the core is down. */
    fun fetchImageBytes(url: String): ByteArray? {
        val layer = media ?: return null
        return try {
            runBlocking { layer.fetchImage(url, emptyMap()).bytes }
        } catch (e: Exception) {
            Log.w(TAG, "fetchImage failed: $url", e)
            null
        }
    }
}

private const val LOW_FREE_BYTES = 300L * 1024 * 1024

/** Disk budget in MiB: the full budget with 300 MB or more free, the low budget below. */
internal fun cacheBudgetMb(freeBytes: Long): Int =
    if (freeBytes >= LOW_FREE_BYTES) MediaLayerSetup.BUDGET_MB.toInt() else MediaLayerSetup.LOW_BUDGET_MB.toInt()

/** Network transport for the core: okhttp, cache owned by MediaLayer. */
class HttpFetcher : Fetcher {

    private val client = Network.client.newBuilder().build()

    override suspend fun fetch(request: FetchRequest): FetchResponse = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (key, value) -> builder.addHeader(key, value) }
        val response = client.newCall(builder.build()).execute()
        val body = response.body
        val headers = HashMap<String, String>()
        response.headers.names().forEach { name -> headers[name] = response.headers[name] ?: "" }
        FetchResponse(
            status = response.code.toUShort(),
            headers = headers,
            body = if (body != null) StreamBodyReader(body.byteStream()) else EmptyBodyReader,
        )
    }
}

private object EmptyBodyReader : BodyReader {
    override suspend fun nextChunk(): ByteArray? = null
    override fun release() {}
}

class StreamBodyReader(private val stream: InputStream) : BodyReader {

    private val buffer = ByteArray(64 * 1024)

    override suspend fun nextChunk(): ByteArray? = withContext(Dispatchers.IO) {
        val read = stream.read(buffer)
        if (read <= 0) null else buffer.copyOf(read)
    }

    override fun release() {
        runCatching { stream.close() }
    }
}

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
 * Coil singleton with the MediaLayer network hook: images decode through
 * coil2, network and disk belong to the MediaLayer core.
 */
object Images {

    lateinit var loader: ImageLoader
        private set

    fun init(app: Application) {
        loader = ImageLoader(app).newBuilder()
            .memoryCache { MemoryCache.Builder(app).maxSizePercent(0.15).build() }
            .diskCache(null)
            .allowRgb565(true)
            .okHttpClient(
                Network.client.newBuilder()
                    .addInterceptor(MediaLayerInterceptor())
                    .build(),
            )
            .build()
        Coil.setImageLoader(loader)
    }
}

/**
 * Coil network hook: every image request answers from MediaLayer
 * (cache + budget); on core failure the request passes through.
 */
class MediaLayerInterceptor : okhttp3.Interceptor {

    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
        val request = chain.request()
        val bytes = MediaLayerSetup.fetchImageBytes(request.url.toString())
            ?: return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(bytes.toResponseBody("image/jpeg".toMediaTypeOrNull()))
            .build()
    }
}